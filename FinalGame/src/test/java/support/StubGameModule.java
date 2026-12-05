import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** A의 흐름 검사용 스텁. 이동은 무시하고 유효한 공격 한 번으로 현재 몬스터를 처치한다. */
public final class StubGameModule implements GameModule<StubGameModule.State> {
    /** A의 방 실행부 검사용 구성. 스텁은 규칙 버전을 해석하지 않고 스테이지 ID 개수만 사용한다. */
    public static final MatchPlan PLAN = new MatchPlan("stub-1", List.of("stage-1", "stage-2"));
    private static final int TRANSITION_TICKS = 40;

    public record State(MatchSetup setup, GameSnapshot view, long nextStageTick, int nextEntityId) { }

    // 계약 검사에 쓸 플레이어와 첫 몬스터를 배치한다.
    @Override
    public StepResult<State> start(MatchSetup setup) {
        List<GameSnapshot.Player> players = new ArrayList<>();
        for (int i = 0; i < setup.playerIds().size(); i++) {
            players.add(new GameSnapshot.Player(setup.playerIds().get(i), 40 + i * 60, 100, 100, 100));
        }
        GameSnapshot.Monster monster = monster(1);
        GameSnapshot view = new GameSnapshot(setup.startTick(), GameSnapshot.Phase.RUNNING,
                1, players, List.of(monster), List.of());
        return StepResult.accepted(new State(setup, view, 0, 2), List.of(
                new GameDomainEvent.MatchStarted(setup.playerIds(), setup.stageDefinitionIds().size()),
                new GameDomainEvent.StageStarted(1, setup.stageDefinitionIds().getFirst()),
                spawned(1, monster)));
    }

    // 테스트 게임의 참가자 입력을 검증하고 처리한다.
    @Override
    public StepResult<State> handle(State state, ActorContext actor, GameInput input) {
        Objects.requireNonNull(input);
        if (!state.setup().playerIds().contains(actor.playerId())) {
            return StepResult.rejected(state, GameError.NOT_MEMBER);
        }
        GameSnapshot view = state.view();
        if (view.phase() != GameSnapshot.Phase.RUNNING) {
            return StepResult.rejected(state, GameError.NOT_PLAYING);
        }
        return switch (input) {
            case GameInput.BuyHeal ignored -> StepResult.rejected(state, GameError.SHOP_UNAVAILABLE);
            case GameInput.BuyPotion ignored -> StepResult.rejected(state, GameError.SHOP_UNAVAILABLE);
            case GameInput.UsePotion ignored -> StepResult.rejected(state, GameError.SHOP_UNAVAILABLE);
            case GameInput.Interact ignored -> StepResult.rejected(state, GameError.ITEM_UNAVAILABLE);
            case GameInput.Move ignored -> StepResult.accepted(state, List.of());
            case GameInput.Attack ignored -> killMonster(state, actor);
        };
    }

    // 테스트 몬스터를 처치하고 다음 스테이지나 승리를 기록한다.
    private StepResult<State> killMonster(State state, ActorContext actor) {
        GameSnapshot view = state.view();
        boolean lastStage = view.stageId() == state.setup().stageDefinitionIds().size();
        List<GameDomainEvent> events = new ArrayList<>();
        events.add(new GameDomainEvent.MonsterKilled(view.stageId(),
                view.monsters().getFirst().entityId(), actor.playerId()));
        events.add(new GameDomainEvent.StageCleared(view.stageId()));
        if (lastStage) {
            events.add(new GameDomainEvent.MatchCleared(view.stageId()));
        }
        GameSnapshot updated = new GameSnapshot(view.tick(),
                lastStage ? GameSnapshot.Phase.CLEARED : GameSnapshot.Phase.TRANSITION,
                view.stageId(), view.players(), List.of(), List.of());
        // handle는 다음 틱 직전에 호출된다. 처치 확정 틱으로부터 40틱 뒤에 전환한다.
        long nextStageTick = lastStage ? 0 : view.tick() + 1 + TRANSITION_TICKS;
        return StepResult.accepted(new State(state.setup(), updated, nextStageTick,
                state.nextEntityId()), events);
    }

    // 테스트 게임의 틱을 한 번 진행하고 예정된 상태를 반영한다.
    @Override
    public StepResult<State> advance(State state, long nextTick) {
        GameSnapshot view = state.view();
        if (nextTick != view.tick() + 1) {
            throw new IllegalArgumentException("Advance exactly one tick at a time");
        }
        if (view.phase() == GameSnapshot.Phase.TRANSITION && nextTick >= state.nextStageTick()) {
            int stageId = view.stageId() + 1;
            GameSnapshot.Monster monster = monster(state.nextEntityId());
            GameSnapshot updated = new GameSnapshot(nextTick, GameSnapshot.Phase.RUNNING,
                    stageId, view.players(), List.of(monster), List.of());
            return StepResult.accepted(new State(state.setup(), updated, 0, state.nextEntityId() + 1),
                    List.of(new GameDomainEvent.StageStarted(stageId,
                            state.setup().stageDefinitionIds().get(stageId - 1)), spawned(stageId, monster)));
        }
        GameSnapshot updated = new GameSnapshot(nextTick, view.phase(), view.stageId(),
                view.players(), view.monsters(), view.bullets());
        return StepResult.accepted(new State(state.setup(), updated,
                state.nextStageTick(), state.nextEntityId()), List.of());
    }

    // 진행 중인 테스트 경기를 취소한다.
    @Override
    public StepResult<State> abort(State state, AbortReason reason) {
        Objects.requireNonNull(reason);
        if (state.view().phase().terminal()) {
            return StepResult.accepted(state, List.of());
        }
        GameSnapshot view = state.view();
        GameSnapshot updated = new GameSnapshot(view.tick(), GameSnapshot.Phase.ABORTED,
                view.stageId(), view.players(), view.monsters(), List.of());
        return StepResult.accepted(new State(state.setup(), updated, 0, state.nextEntityId()),
                List.of(new GameDomainEvent.MatchAborted(view.stageId(), reason)));
    }

    // 테스트 게임의 현재 공개 상태를 반환한다.
    @Override
    public GameSnapshot snapshot(State state) {
        return state.view();
    }

    // 계약 검사에 사용할 고정 몬스터를 만든다.
    private static GameSnapshot.Monster monster(int id) {
        return new GameSnapshot.Monster("M" + id, "stub", 400, 200, 40, 40);
    }

    // 테스트 몬스터의 등장 이벤트를 만든다.
    private static GameDomainEvent.MonsterSpawned spawned(int stageId, GameSnapshot.Monster monster) {
        return new GameDomainEvent.MonsterSpawned(stageId, monster.entityId(), monster.kindId(),
                monster.x(), monster.y(), monster.maxHp());
    }
}
