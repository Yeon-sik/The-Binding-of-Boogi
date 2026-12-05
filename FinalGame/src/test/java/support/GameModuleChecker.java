import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * GameModuleDriver가 게임 모듈의 결과마다 호출하는 계약 검사.
 * 체력·속도·몬스터 수 같은 RuleSet 값은 보지 않고 CONTRACT 1·3~6절의 구조 규칙만 검사한다.
 * 위반하면 메시지 앞에 CONTRACT 절 번호([CONTRACT n])를 붙인 ContractViolation을 던진다.
 */
public final class GameModuleChecker {
    /** 게임 모듈이 공통 계약을 어겼다. 메시지의 [CONTRACT n]은 docs/CONTRACT.md의 n절이다. */
    public static final class ContractViolation extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        ContractViolation(String message) { super(message); }
    }

    private final MatchSetup setup;
    private final int totalStages;
    private final Set<String> spawned = new HashSet<>(); // 이 경기에서 MONSTER_SPAWNED로 알린 몬스터
    private final Set<String> alive = new HashSet<>();   // 생성됐고 아직 처치되지 않은 몬스터
    private final Set<String> downed = new HashSet<>();  // PLAYER_DOWN을 받은 참가자
    private final Map<String, GameSnapshot.RoomVisit> discoveredRooms = new HashMap<>();
    private final Set<String> clearedRooms = new HashSet<>();
    private final Set<String> acquiredItems = new HashSet<>();
    private DungeonLayout layout;
    private long lastDiscovery;
    private int stage;                    // 마지막 STAGE_STARTED 번호. 전환 중에는 이전 스테이지가 남는다
    private int clearedStage;             // 마지막 STAGE_CLEARED 번호
    private GameSnapshot.Phase endPhase;  // 종료 이벤트가 정한 종료 상태. 진행 중이면 null
    private long tick;                    // 마지막으로 완료한 틱

    GameModuleChecker(MatchSetup setup) {
        this.setup = setup;
        this.totalStages = setup.stageDefinitionIds().size();
    }

    void afterStart(StepResult<?> result, GameSnapshot view) {
        require(result.error() == null, "[CONTRACT 4] start cannot be rejected");
        List<GameDomainEvent> events = result.events();
        require(!events.isEmpty() && events.getFirst() instanceof GameDomainEvent.MatchStarted started
                && Set.copyOf(started.playerIds()).equals(Set.copyOf(setup.playerIds()))
                && started.totalStages() == totalStages,
                "[CONTRACT 6] start must emit MATCH_STARTED(participants, " + totalStages + " stages) first: " + events);
        tick = setup.startTick();
        apply(events.subList(1, events.size()));
        require(stage == 1, "[CONTRACT 6] start must emit STAGE_STARTED(1) right after MATCH_STARTED: " + events);
        checkView(view, "start");
    }

    <S> void afterHandle(S before, GameSnapshot beforeView, String actorId,
            StepResult<S> result, GameSnapshot after) {
        if (result.error() != null) {
            require(result.nextState() == before && after.equals(beforeView),
                    "[CONTRACT 4] a rejected input must return the same, unchanged state (" + result.error() + ")");
            return;
        }
        require(beforeView.phase() == GameSnapshot.Phase.RUNNING,
                "[CONTRACT 5] input in phase " + beforeView.phase() + " must be rejected with NOT_PLAYING");
        require(!downed.contains(actorId), "[CONTRACT 5] input from downed player " + actorId + " must be rejected");
        apply(result.events());
        checkView(after, "handle");
    }

    void afterAdvance(long nextTick, StepResult<?> result, GameSnapshot after) {
        require(result.error() == null, "[CONTRACT 4] only handle can reject; advance must accept");
        tick = nextTick;
        apply(result.events());
        checkView(after, "advance(" + nextTick + ")");
    }

    void afterAbort(GameSnapshot before, GameModule.AbortReason reason, StepResult<?> result, GameSnapshot after) {
        require(result.error() == null, "[CONTRACT 4] only handle can reject; abort must accept");
        if (endPhase != null) {
            require(result.events().isEmpty() && after.equals(before),
                    "[CONTRACT 4] abort of an ended match must return it unchanged without events: " + result.events());
            return;
        }
        apply(result.events());
        require(endPhase == GameSnapshot.Phase.ABORTED
                && result.events().getLast().equals(new GameDomainEvent.MatchAborted(stage, reason)),
                "[CONTRACT 6] abort must end the match with MATCH_ABORTED(" + stage + ", " + reason + "): " + result.events());
        checkView(after, "abort");
    }

    /** 이벤트를 순서대로 적용하며 6절의 순서·횟수 규칙을 검사한다. */
    private void apply(List<GameDomainEvent> events) {
        for (GameDomainEvent event : events) {
            require(endPhase == null, "[CONTRACT 6] no events after the match has ended: " + event);
            switch (event) {
                case GameDomainEvent.MatchStarted e -> require(false, "[CONTRACT 6] MATCH_STARTED comes only from start: " + e);
                case GameDomainEvent.StageStarted e -> {
                    require(e.stageId() == stage + 1 && clearedStage == stage && e.stageId() <= totalStages,
                            "[CONTRACT 6] stage " + e.stageId() + " can start only after stage " + stage + " clears: " + e);
                    require(e.definitionId().equals(setup.stageDefinitionIds().get(e.stageId() - 1)),
                            "[CONTRACT 4] stage definition must follow MatchSetup.stageDefinitionIds: " + e);
                    stage = e.stageId();
                    layout = e.layout();
                    discoveredRooms.clear();
                    clearedRooms.clear();
                }
                case GameDomainEvent.DungeonRoomDiscovered e -> {
                    current(e);
                    require(clearedStage < stage && alive.isEmpty() && clearedRooms.size() == discoveredRooms.size()
                                    && e.visit().number() > lastDiscovery
                                    && discoveredRooms.putIfAbsent(e.visit().roomId(), e.visit()) == null,
                            "[CONTRACT 6] dungeon rooms are discovered once with increasing visits: " + e);
                    lastDiscovery = e.visit().number();
                }
                case GameDomainEvent.DungeonRoomCleared e -> {
                    current(e);
                    require(clearedStage < stage && alive.isEmpty()
                                    && e.visit().equals(discoveredRooms.get(e.visit().roomId()))
                                    && clearedRooms.add(e.visit().roomId()),
                            "[CONTRACT 6] a discovered dungeon room clears once after its monsters are defeated: " + e);
                }
                case GameDomainEvent.MonsterSpawned e -> {
                    current(e);
                    require(clearedStage < stage, "[CONTRACT 6] monsters spawn only in a running stage: " + e);
                    require(spawned.add(e.entityId()), "[CONTRACT 3] entity IDs are never reused in a match: " + e);
                    alive.add(e.entityId());
                }
                case GameDomainEvent.DungeonRoomReset e -> {
                    current(e);
                    require(clearedStage < stage && discoveredRooms.containsKey(e.visit().roomId())
                            && !clearedRooms.contains(e.visit().roomId()) && e.visit().number() >= lastDiscovery,
                            "[CONTRACT 6] only an unfinished current combat room can reset");
                    alive.clear();
                }
                case GameDomainEvent.ItemAcquired e -> {
                    current(e); participant(e.playerId(), e);
                    require(clearedStage < stage && !downed.contains(e.playerId()) && acquiredItems.add(e.sourceId()),
                            "[CONTRACT 6] only a living participant can acquire a run item");
                }
                case GameDomainEvent.MonsterKilled e -> {
                    current(e);
                    require(alive.remove(e.entityId()), "[CONTRACT 7] only a spawned, living monster can be killed, once: " + e);
                    participant(e.killerPlayerId(), e);
                }
                case GameDomainEvent.PlayerDown e -> {
                    current(e);
                    participant(e.playerId(), e);
                    require(downed.add(e.playerId()), "[CONTRACT 1] a downed player does not revive in the same match: " + e);
                }
                case GameDomainEvent.StageCleared e -> {
                    current(e);
                    require(!downed.containsAll(setup.playerIds()),
                            "[CONTRACT 6] all participants down requires MATCH_FAILED, not STAGE_CLEARED");
                    require(clearedStage < stage, "[CONTRACT 6] STAGE_CLEARED happens once per stage: " + e);
                    require(alive.isEmpty(), "[CONTRACT 6] STAGE_CLEARED needs every monster killed, alive: " + alive);
                    clearedStage = stage;
                }
                case GameDomainEvent.MatchCleared e -> {
                    current(e);
                    require(!downed.containsAll(setup.playerIds()),
                            "[CONTRACT 6] all participants down requires MATCH_FAILED, not MATCH_CLEARED");
                    require(stage == totalStages && clearedStage == stage,
                            "[CONTRACT 6] MATCH_CLEARED comes right after the last stage clears: " + e);
                    endPhase = GameSnapshot.Phase.CLEARED;
                }
                case GameDomainEvent.MatchFailed e -> {
                    current(e);
                    require(downed.containsAll(setup.playerIds()), "[CONTRACT 6] MATCH_FAILED needs every participant down: " + e);
                    endPhase = GameSnapshot.Phase.FAILED;
                }
                case GameDomainEvent.MatchAborted e -> {
                    current(e);
                    endPhase = GameSnapshot.Phase.ABORTED;
                }
            }
        }
    }

    /** 한 번의 호출이 끝난 뒤 공개될 스냅샷이 지금까지의 이벤트와 맞는지 검사한다. */
    private void checkView(GameSnapshot view, String operation) {
        require(view.tick() == tick, "[CONTRACT 6] snapshot tick after " + operation + " must be " + tick + ", was " + view.tick());
        require(view.stageId() == stage, "[CONTRACT 5] snapshot stageId must stay at the last started stage " + stage
                + ", was " + view.stageId());
        require(discoveredRooms.isEmpty() ? view.dungeon() == null
                        : view.dungeon() != null && view.dungeon().visitedRooms().equals(discoveredRooms.keySet())
                                && view.dungeon().clearedRooms().equals(clearedRooms) && view.roomVisit().number() >= lastDiscovery
                                && Objects.equals(view.dungeon().layout(), layout),
                "[CONTRACT 6] dungeon snapshot agrees with the room events");
        if (endPhase != null) {
            require(view.phase() == endPhase, "[CONTRACT 6] phase must be " + endPhase + " after its end event, was " + view.phase());
        } else {
            require(!view.phase().terminal(), "[CONTRACT 6] phase " + view.phase()
                    + " needs MATCH_CLEARED, MATCH_FAILED or MATCH_ABORTED in the same result");
            require(clearedStage < totalStages, "[CONTRACT 6] the last STAGE_CLEARED must be followed by MATCH_CLEARED");
            GameSnapshot.Phase expected = clearedStage == stage
                    ? GameSnapshot.Phase.TRANSITION : GameSnapshot.Phase.RUNNING;
            require(view.phase() == expected, "[CONTRACT 6] phase after " + operation + " must be " + expected
                    + ", was " + view.phase());
        }
        require(Set.copyOf(view.players().stream().map(GameSnapshot.Player::playerId).toList())
                .equals(Set.copyOf(setup.playerIds())), "[CONTRACT 3] snapshot player IDs must equal the match participants");
        for (GameSnapshot.Player player : view.players()) {
            require((player.hp() == 0) == downed.contains(player.playerId()),
                    "[CONTRACT 4] hp 0 and PLAYER_DOWN must happen together: " + player);
        }
        for (GameSnapshot.Monster monster : view.monsters()) {
            require(spawned.contains(monster.entityId()), "[CONTRACT 6] snapshot monster needs MONSTER_SPAWNED first: " + monster);
        }
        require(Set.copyOf(view.monsters().stream().filter(monster -> monster.hp() > 0)
                .map(GameSnapshot.Monster::entityId).toList()).equals(alive),
                "[CONTRACT 6] snapshot living monster IDs must match spawned minus killed: " + alive);
    }

    private void current(GameDomainEvent event) {
        require(event.stageId() == stage, "[CONTRACT 6] event stageId must be the current stage " + stage + ": " + event);
    }

    private void participant(String playerId, GameDomainEvent event) {
        require(setup.playerIds().contains(playerId), "[CONTRACT 3] player must be a match participant: " + event);
    }

    private static void require(boolean condition, String message) {
        if (!condition) { throw new ContractViolation(message); }
    }
}
