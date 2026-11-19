package networkgame.game.api;

import java.util.ArrayList;
import java.util.List;

import networkgame.protocol.LobbySnapshot;
import networkgame.protocol.VerifiedSnapshot;

// 테스트용 게임 모듈로 준비·시작·입력·종료 순서와 공통 데이터의 불변 조건을 확인한다.
/** M0 계약·예제만 검증한다. 실제 전투·네트워크의 M1~M4 수용 검사를 대체하지 않는다. */
public final class M0AcceptanceTest {
    private M0AcceptanceTest() { }

    public static void main(String[] args) {
        readiness();
        twoStages();
        cancellation();
        contractGuards();
        immutableData();
        replaceModule();
        sharedModule();
        contractChecker();
        System.out.println("ALL M0 TESTS PASSED: 8 groups (java.base only; no sockets, DB or Swing)");
    }

    private static void readiness() {
        var driver = driver();
        check(driver.snapshot().isEmpty(), "No game snapshot before start");
        expect(IllegalStateException.class, driver::step);
        expect(IllegalArgumentException.class, () -> driver.setReady("P3", true));
        check(driver.setReady("P1", true).isEmpty(), "One ready player cannot start");
        driver.setReady("P1", false);
        check(driver.setReady("P2", true).isEmpty(), "Ready cancellation is respected");
        List<GameDomainEvent> events = driver.setReady("P1", true);
        check(events.equals(List.of(new GameDomainEvent.MatchStarted(List.of("P1", "P2"), 2),
                new GameDomainEvent.StageStarted(1, "stage-1"),
                new GameDomainEvent.MonsterSpawned(1, "M1", "stub", 400, 200, 40))), "Start event order");
        check(driver.setReady("P1", true).isEmpty() && driver.setReady("P2", true).isEmpty(),
                "Duplicate ready does not start again");
        check(view(driver).tick() == 100 && view(driver).stageId() == 1, "Setup start tick and first stage");
        pass("ready, cancel ready and start exactly once");
    }

    private static void twoStages() {
        var driver = started();
        GameSnapshot first = view(driver);
        driver.submit("P2", new GameInput.Attack(1, 0));
        driver.submit("P1", new GameInput.Attack(0, 1));
        check(view(driver).equals(first), "Queued input is not visible before the next tick");
        check(driver.step().equals(List.of(new GameDomainEvent.MonsterKilled(1, "M1", "P2"),
                new GameDomainEvent.StageCleared(1))), "First attacker wins; no duplicate kill");
        check(driver.lastRejections().equals(List.of(GameModule.GameError.NOT_PLAYING)),
                "Second attack in the same tick reaches the module and is rejected");
        check(view(driver).tick() == 101 && view(driver).phase() == GameSnapshot.Phase.TRANSITION,
                "First kill belongs to tick 101");
        for (int i = 0; i < 39; i++) {
            driver.submit("P1", new GameInput.Attack(1, 0));
            check(driver.step().isEmpty(), "No early transition or attack during transition");
            // CONTRACT 5절: 전환 중 입력은 A를 통과하고 B가 NOT_PLAYING으로 거절한다.
            check(driver.lastRejections().equals(List.of(GameModule.GameError.NOT_PLAYING)),
                    "Transition input reaches the module and is rejected");
        }
        check(view(driver).tick() == 140 && view(driver).stageId() == 1, "Wait all 40 ticks");
        driver.submit("P1", new GameInput.Attack(1, 0));
        check(driver.step().equals(List.of(new GameDomainEvent.StageStarted(2, "stage-2"),
                new GameDomainEvent.MonsterSpawned(2, "M2", "stub", 400, 200, 40))), "Second stage at tick 141");
        check(view(driver).tick() == 141 && view(driver).monsters().getFirst().entityId().equals("M2"),
                "Entity IDs are not reused in a match");
        check(first.stageId() == 1 && first.monsters().getFirst().entityId().equals("M1"),
                "Previously published snapshot remains unchanged");
        driver.submit("P1", new GameInput.Attack(-1, 0));
        driver.submit("P2", new GameInput.Attack(-1, 0));
        check(driver.step().equals(List.of(new GameDomainEvent.MonsterKilled(2, "M2", "P1"),
                new GameDomainEvent.StageCleared(2), new GameDomainEvent.MatchCleared(2))), "Clear order and count");
        GameSnapshot cleared = view(driver);
        check(cleared.phase() == GameSnapshot.Phase.CLEARED && cleared.tick() == 142, "Final clear tick");
        driver.submit("P1", new GameInput.Attack(1, 0));
        check(driver.step().isEmpty() && driver.abort(GameModule.AbortReason.PLAYER_LEFT).isEmpty(),
                "No more events after clear");
        check(view(driver).equals(cleared), "Finished view remains stable");
        pass("queued input -> stage 1 kill -> 40 ticks -> stage 2 kill -> clear exactly once");
    }

    private static void cancellation() {
        for (boolean duringTransition : List.of(false, true)) {
            var driver = started();
            driver.submit("P1", new GameInput.Attack(1, 0));
            if (duringTransition) { driver.step(); }
            check(driver.abort(GameModule.AbortReason.CONNECTION_LOST).equals(List.of(
                    new GameDomainEvent.MatchAborted(1, GameModule.AbortReason.CONNECTION_LOST))), "Abort once");
            check(driver.abort(GameModule.AbortReason.PLAYER_LEFT).isEmpty(), "Duplicate abort has no events");
            GameSnapshot aborted = view(driver);
            check(aborted.phase() == GameSnapshot.Phase.ABORTED, "Abort is terminal");
            for (int i = 0; i < 41; i++) { check(driver.step().isEmpty(), "No delayed transition after abort"); }
            check(view(driver).equals(aborted), "Queued attacks cannot change aborted state");
        }
        pass("abort in combat and transition, pending input cleared, no delayed restart");
    }

    private static void contractGuards() {
        expect(IllegalArgumentException.class, () -> new GameInput.Move(2, 0));
        expect(IllegalArgumentException.class, () -> new GameInput.Attack(0, 0));
        expect(IllegalArgumentException.class, () -> new GameInput.Attack(1, 1));
        expect(IllegalArgumentException.class, () -> new GameInput.Attack(Integer.MIN_VALUE, 1));
        expect(IllegalArgumentException.class, () -> new MatchSetup("R1", "bad", "mvp-1",
                List.of("P1", "P2"), List.of("stage-1"), 0));
        expect(IllegalArgumentException.class, () -> setup(List.of("P1", "P1"), List.of("stage-1")));
        expect(IllegalArgumentException.class, () -> setup(List.of("P1", "P2"), List.of()));
        expect(IllegalArgumentException.class, () -> new GameSnapshot.Player("P1", 0, 0, 101, 100));
        // Shared records reject values the v6 codec could not carry before they leave B's module.
        expect(IllegalArgumentException.class, () -> new GameSnapshot.Player("1", 0, 0, 1, 1));
        expect(IllegalArgumentException.class, () -> new GameSnapshot.Monster("B1", "stub", 0, 0, 1, 1));
        expect(IllegalArgumentException.class, () -> new GameSnapshot.Monster("M1", "bad kind", 0, 0, 1, 1));
        expect(IllegalArgumentException.class, () -> new GameSnapshot.Bullet("B1", "M1", 0, 0));
        var p1 = new GameSnapshot.Player("P1", 0, 0, 1, 1);
        expect(IllegalArgumentException.class, () -> new GameSnapshot(0, GameSnapshot.Phase.RUNNING, 1,
                List.of(p1, p1), List.of(), List.of()));
        var m1 = new GameSnapshot.Monster("M1", "stub", 0, 0, 1, 1);
        expect(IllegalArgumentException.class, () -> new GameSnapshot(0, GameSnapshot.Phase.RUNNING, 1,
                List.of(p1), List.of(m1, m1), List.of()));
        expect(IllegalArgumentException.class, () -> new GameSnapshot(0, GameSnapshot.Phase.RUNNING, 0,
                List.of(p1), List.of(), List.of()));
        expect(IllegalArgumentException.class, () -> new GameDomainEvent.PlayerDown(1, "P1", "hit|monster"));
        expect(IllegalArgumentException.class, () -> new GameDomainEvent.MatchFailed(1, ""));
        expect(IllegalArgumentException.class, () -> new GameDomainEvent.MonsterKilled(1, "M1", null));
        expect(IllegalArgumentException.class, () -> new GameDomainEvent.StageStarted(0, "stage-1"));
        expect(IllegalArgumentException.class, () -> new GameDomainEvent.MonsterSpawned(1, "M1", "stub", 0, 0, 0));
        expect(IllegalArgumentException.class, () -> new GameDomainEvent.MatchStarted(List.of("P1"), 0));
        expect(IllegalArgumentException.class, () -> new GameDomainEvent.MatchAborted(0,
                GameModule.AbortReason.INTERNAL_ERROR));
        expect(IllegalArgumentException.class, () -> new MatchPlan("mvp 1", List.of("stage-1")));
        expect(IllegalArgumentException.class, () -> new MatchPlan("mvp-1", List.of()));
        // B가 화면 검사에서 직접 만드는 대기방·봉투도 A의 Codec이 실을 수 있는 값만 허용한다.
        expect(IllegalArgumentException.class, () -> new LobbySnapshot("room-1", LobbySnapshot.Phase.WAITING, List.of()));
        expect(IllegalArgumentException.class, () -> new LobbySnapshot.Member("alice", true));
        expect(IllegalArgumentException.class, () -> new LobbySnapshot("R1", LobbySnapshot.Phase.WAITING,
                List.of(new LobbySnapshot.Member("P1", true), new LobbySnapshot.Member("P1", false))));
        var game = new GameSnapshot(0, GameSnapshot.Phase.RUNNING, 1, List.of(p1), List.of(), List.of());
        check(new VerifiedSnapshot(1, "R1", MATCH_1, "mvp-1", 1, HASH, game).sequence() == 1, "Valid envelope");
        expect(IllegalArgumentException.class, () -> new VerifiedSnapshot(0, "R1", MATCH_1, "mvp-1", 1, HASH, game));
        expect(IllegalArgumentException.class, () -> new VerifiedSnapshot(1, "room-1", MATCH_1, "mvp-1", 1, HASH, game));
        expect(IllegalArgumentException.class, () -> new VerifiedSnapshot(1, "R1", "bad", "mvp-1", 1, HASH, game));
        expect(IllegalArgumentException.class, () -> new VerifiedSnapshot(1, "R1", MATCH_1, "mvp 1", 1, HASH, game));
        expect(IllegalArgumentException.class, () -> new VerifiedSnapshot(1, "R1", MATCH_1, "mvp-1", 0, HASH, game));
        expect(IllegalArgumentException.class, () -> new VerifiedSnapshot(1, "R1", MATCH_1, "mvp-1", 1,
                HASH.toUpperCase(java.util.Locale.ROOT), game));
        var module = new StubGameModule();
        var initial = module.start(setup()).nextState();
        var rejected = module.handle(initial, new GameModule.ActorContext("P3"), new GameInput.Attack(1, 0));
        check(rejected.error() == GameModule.GameError.NOT_MEMBER && rejected.nextState() == initial
                && rejected.events().isEmpty(), "Rejected input keeps exact state and emits no events");
        expect(IllegalArgumentException.class, () -> new StepResult<>(initial,
                List.of(new GameDomainEvent.StageCleared(1)), GameModule.GameError.NOT_PLAYING));
        expect(IllegalArgumentException.class, () -> module.advance(initial, 102));
        var changed = module.handle(initial, new GameModule.ActorContext("P1"), new GameInput.Attack(1, 0));
        check(changed.nextState().setup().equals(initial.setup()), "Game keeps room and match identity");
        // Stage count comes from B's MatchPlan, not from the driver or a hard-coded two-stage state machine.
        var onePlan = new MatchPlan("mvp-1", List.of("only-stage"));
        var single = new GameModuleDriver<>(module, onePlan.setup("R1", MATCH_1, List.of("P1", "P2"), 100));
        single.setReady("P1", true);
        single.setReady("P2", true);
        single.submit("P1", new GameInput.Attack(1, 0));
        check(single.step().contains(new GameDomainEvent.MatchCleared(1)), "Declared last stage determines clear");
        pass("typed input limits, shared ID/reason/lobby/envelope formats, unchanged rejection, plan stage count");
    }

    private static void immutableData() {
        var players = new ArrayList<>(List.of("P1", "P2"));
        var stages = new ArrayList<>(List.of("stage-1", "stage-2"));
        var setup = setup(players, stages);
        var started = new GameDomainEvent.MatchStarted(players, stages.size());
        players.clear();
        stages.clear();
        check(setup.playerIds().size() == 2 && setup.stageDefinitionIds().size() == 2
                && started.playerIds().size() == 2, "Setup and event detach source lists");
        var members = new ArrayList<>(List.of(new LobbySnapshot.Member("P1", false)));
        var lobby = new LobbySnapshot("R1", LobbySnapshot.Phase.WAITING, members);
        members.clear();
        check(lobby.members().size() == 1, "Lobby detaches source list");
        var result = new StubGameModule().start(setup);
        var view = result.nextState().view();
        expect(UnsupportedOperationException.class, () -> setup.playerIds().clear());
        expect(UnsupportedOperationException.class, () -> started.playerIds().clear());
        expect(UnsupportedOperationException.class, () -> view.players().clear());
        expect(UnsupportedOperationException.class, () -> view.monsters().clear());
        expect(UnsupportedOperationException.class, () -> view.bullets().clear());
        expect(UnsupportedOperationException.class, () -> result.events().clear());
        expect(UnsupportedOperationException.class, () -> lobby.members().clear());
        pass("immutable setup, events, snapshots and lobby data");
    }

    private static void replaceModule() {
        var driver = new GameModuleDriver<>(new InputProbeModule(), setup());
        driver.setReady("P1", true);
        driver.setReady("P2", true);
        driver.submit("P1", new GameInput.Move(1, 0));
        driver.submit("P2", new GameInput.Attack(0, -1));
        driver.submit("P1", new GameInput.Move(-1, 0));
        check(view(driver).players().getFirst().x() == 0, "Replacement waits for tick");
        driver.step();
        check(view(driver).tick() == 101 && view(driver).players().getFirst().x() == 123,
                "Different state type, same driver, ordered input then advance");
        check(driver.abort(GameModule.AbortReason.INTERNAL_ERROR).equals(List.of(
                new GameDomainEvent.MatchAborted(1, GameModule.AbortReason.INTERNAL_ERROR))), "Replacement abort");
        check(driver.abort(GameModule.AbortReason.INTERNAL_ERROR).isEmpty() && driver.step().isEmpty(),
                "Replacement also obeys terminal event contract");
        pass("module replacement without casts or changes to the driver");
    }

    private static void sharedModule() {
        var module = new StubGameModule(); // One stateless instance serves both rooms.
        var room1 = new GameModuleDriver<>(module, StubGameModule.PLAN.setup("R1", MATCH_1, List.of("P1", "P2"), 0));
        var room2 = new GameModuleDriver<>(module, StubGameModule.PLAN.setup("R2", MATCH_2, List.of("P1", "P2"), 500));
        room1.setReady("P1", true);
        room2.setReady("P1", true);
        check(room1.setReady("P2", true).contains(new GameDomainEvent.MatchStarted(List.of("P1", "P2"), 2))
                && !room2.setReady("P2", true).isEmpty(), "Both rooms start from the plan's stage count");
        room1.submit("P1", new GameInput.Attack(1, 0));
        check(room1.step().contains(new GameDomainEvent.StageCleared(1)) && room2.step().isEmpty(),
                "Input in one room does not reach the other");
        check(view(room1).phase() == GameSnapshot.Phase.TRANSITION && view(room1).tick() == 1
                && view(room2).phase() == GameSnapshot.Phase.RUNNING && view(room2).tick() == 501
                && view(room2).monsters().getFirst().hp() == 40, "Room state, tick and monster stay isolated");
        check(room2.abort(GameModule.AbortReason.PLAYER_LEFT).equals(List.of(
                new GameDomainEvent.MatchAborted(1, GameModule.AbortReason.PLAYER_LEFT))), "Abort one room");
        List<GameDomainEvent> later = List.of();
        for (int i = 0; i < 40; i++) { later = room1.step(); }
        check(later.contains(new GameDomainEvent.StageStarted(2, "stage-2"))
                && view(room2).phase() == GameSnapshot.Phase.ABORTED, "Other room continues after abort");
        pass("one stateless module instance shared by two rooms keeps matches isolated");
    }

    /** 드라이버가 B의 흔한 계약 위반을 그 자리에서 알려주는지 검사한다. */
    private static void contractChecker() {
        fullMatch(new FaultyModule(Fault.NONE)); // 결함을 넣지 않은 감싸기는 끝까지 통과한다.
        // 같은 틱에 마지막 몬스터와 전원이 쓰러졌을 때 올바른 실패 결과는 허용한다.
        var initial = new StubGameModule().start(setup());
        var checker = new GameModuleChecker(setup());
        checker.afterStart(initial, initial.nextState().view());
        var downed = initial.nextState().view().players().stream()
                .map(p -> new GameSnapshot.Player(p.playerId(), p.x(), p.y(), 0, p.maxHp())).toList();
        var failed = new GameSnapshot(101, GameSnapshot.Phase.FAILED, 1, downed, List.of(), List.of());
        checker.afterAdvance(101, StepResult.accepted(failed, List.of(
                new GameDomainEvent.MonsterKilled(1, "M1", "P1"),
                new GameDomainEvent.PlayerDown(1, "P1", "CONTACT"),
                new GameDomainEvent.PlayerDown(1, "P2", "CONTACT"),
                new GameDomainEvent.MatchFailed(1, "ALL_PLAYERS_DOWN"))), failed);
        for (Fault fault : Fault.values()) {
            if (fault == Fault.NONE) { continue; }
            try {
                fullMatch(new FaultyModule(fault));
            } catch (GameModuleChecker.ContractViolation violation) {
                check(violation.getMessage().contains(fault.violation),
                        fault + " reported the wrong rule: " + violation.getMessage());
                continue;
            }
            throw new AssertionError("Expected a contract violation for " + fault);
        }
        pass("driver rejects " + (Fault.values().length - 1) + " faulty modules and accepts a valid all-down failure");
    }

    /** 준비 → 1스테이지 처치 → 전환 중 입력 → 40틱 → 2스테이지 처치 → 종료 후 취소. 검사 지점을 한 번씩 지난다. */
    private static void fullMatch(GameModule<StubGameModule.State> module) {
        var driver = new GameModuleDriver<>(module, setup());
        driver.setReady("P1", true);
        driver.setReady("P2", true);
        driver.submit("P1", new GameInput.Attack(1, 0));
        driver.step();
        driver.submit("P2", new GameInput.Move(1, 0));
        driver.step();
        for (int i = 0; i < 40; i++) { driver.step(); }
        driver.submit("P1", new GameInput.Attack(1, 0));
        driver.step();
        check(view(driver).phase() == GameSnapshot.Phase.CLEARED, "Scenario reaches the final clear");
        driver.abort(GameModule.AbortReason.PLAYER_LEFT);
    }

    /** 스텁에 넣을 계약 위반 하나와, 검사기가 보고해야 하는 메시지 일부. */
    private enum Fault {
        NONE(""),
        WRONG_STAGE_COUNT("MATCH_STARTED"),
        KILL_UNSPAWNED("only a spawned"),
        ACCEPT_DURING_TRANSITION("must be rejected with NOT_PLAYING"),
        CHANGED_REJECTION("rejected input must return the same"),
        STALE_TICK("snapshot tick"),
        ABORT_AFTER_END("abort of an ended match"),
        OMIT_PLAYERS("snapshot player IDs"),
        RETAIN_KILLED("snapshot living monster IDs"),
        OMIT_LIVING_MONSTER("snapshot living monster IDs"),
        CLEAR_ALL_DOWN("all participants down"),
        CLEAR_BEFORE_ALL_DOWN("all participants down");

        private final String violation;

        Fault(String violation) { this.violation = violation; }
    }

    /** StubGameModule을 감싸 결함 하나만 주입한다. 나머지 동작은 스텁과 같다. */
    private static final class FaultyModule implements GameModule<StubGameModule.State> {
        private final StubGameModule stub = new StubGameModule();
        private final Fault fault;

        FaultyModule(Fault fault) { this.fault = fault; }

        @Override
        public StepResult<StubGameModule.State> start(MatchSetup setup) {
            var result = stub.start(setup);
            if (fault != Fault.WRONG_STAGE_COUNT) { return result; }
            var events = new ArrayList<>(result.events());
            events.set(0, new GameDomainEvent.MatchStarted(setup.playerIds(), 3)); // 실제 스테이지는 두 개
            return StepResult.accepted(result.nextState(), events);
        }

        @Override
        public StepResult<StubGameModule.State> handle(StubGameModule.State state, ActorContext actor, GameInput input) {
            GameSnapshot view = state.view();
            if (fault == Fault.ACCEPT_DURING_TRANSITION && view.phase() == GameSnapshot.Phase.TRANSITION) {
                return StepResult.accepted(state, List.of()); // 전환 중 입력을 거절하지 않은 실수
            }
            var result = stub.handle(state, actor, input);
            if (fault == Fault.CHANGED_REJECTION && result.error() != null) {
                // 거절 판정 전에 이동부터 반영한 실수
                var moved = view.players().stream().map(p -> new GameSnapshot.Player(p.playerId(), p.x() + 16, p.y(),
                        p.hp(), p.maxHp())).toList();
                var changed = new StubGameModule.State(state.setup(), new GameSnapshot(view.tick(), view.phase(),
                        view.stageId(), moved, view.monsters(), view.bullets()), state.nextStageTick(), state.nextEntityId());
                return StepResult.rejected(changed, result.error());
            }
            if (fault == Fault.KILL_UNSPAWNED && result.error() == null) {
                var events = result.events().stream().map(e -> e instanceof GameDomainEvent.MonsterKilled k
                        ? new GameDomainEvent.MonsterKilled(k.stageId(), "M99", k.killerPlayerId()) : e).toList();
                return StepResult.accepted(result.nextState(), events);
            }
            if (result.error() == null && result.nextState().view().phase() == GameSnapshot.Phase.CLEARED) {
                var after = result.nextState().view();
                var players = after.players();
                var monsters = after.monsters();
                var events = new ArrayList<>(result.events());
                switch (fault) {
                    case OMIT_PLAYERS -> players = List.of();
                    case RETAIN_KILLED -> monsters = view.monsters(); // 처치 전의 생존 몬스터가 남은 스냅샷
                    case CLEAR_ALL_DOWN, CLEAR_BEFORE_ALL_DOWN -> {
                        players = players.stream().map(p -> new GameSnapshot.Player(p.playerId(), p.x(), p.y(),
                                0, p.maxHp())).toList();
                        int index = fault == Fault.CLEAR_ALL_DOWN ? 1 : 2; // 스테이지 완료 전·후 양쪽을 검사
                        events.add(index, new GameDomainEvent.PlayerDown(after.stageId(), "P1", "CONTACT"));
                        events.add(index + 1, new GameDomainEvent.PlayerDown(after.stageId(), "P2", "CONTACT"));
                    }
                    default -> { return result; }
                }
                var changed = new StubGameModule.State(state.setup(), new GameSnapshot(after.tick(), after.phase(),
                        after.stageId(), players, monsters, after.bullets()), 0, result.nextState().nextEntityId());
                return StepResult.accepted(changed, events);
            }
            return result;
        }

        @Override
        public StepResult<StubGameModule.State> advance(StubGameModule.State state, long nextTick) {
            if (fault == Fault.STALE_TICK) { return StepResult.accepted(state, List.of()); } // 틱을 올리지 않은 실수
            return stub.advance(state, nextTick);
        }

        @Override
        public StepResult<StubGameModule.State> abort(StubGameModule.State state, AbortReason reason) {
            if (fault == Fault.ABORT_AFTER_END && state.view().phase().terminal()) {
                // 이미 끝난 경기에 종료 이벤트를 다시 만든 실수
                return StepResult.accepted(state, List.of(new GameDomainEvent.MatchAborted(state.view().stageId(), reason)));
            }
            return stub.abort(state, reason);
        }

        @Override
        public GameSnapshot snapshot(StubGameModule.State state) {
            var view = stub.snapshot(state);
            return fault == Fault.OMIT_LIVING_MONSTER
                    ? new GameSnapshot(view.tick(), view.phase(), view.stageId(), view.players(), List.of(), view.bullets())
                    : view;
        }
    }

    private static final class InputProbeModule implements GameModule<InputProbeModule.State> {
        private record State(MatchSetup setup, long tick, int commands, GameSnapshot.Phase phase) { }

        @Override
        public StepResult<State> start(MatchSetup setup) {
            return StepResult.accepted(new State(setup, setup.startTick(), 0, GameSnapshot.Phase.RUNNING),
                    List.of(new GameDomainEvent.MatchStarted(setup.playerIds(), setup.stageDefinitionIds().size()),
                            new GameDomainEvent.StageStarted(1, setup.stageDefinitionIds().getFirst())));
        }

        @Override
        public StepResult<State> handle(State state, ActorContext actor, GameInput input) {
            if (!state.setup().playerIds().contains(actor.playerId())) {
                return StepResult.rejected(state, GameError.NOT_MEMBER);
            }
            if (state.phase() != GameSnapshot.Phase.RUNNING) {
                return StepResult.rejected(state, GameError.NOT_PLAYING);
            }
            int digit = input instanceof GameInput.Move move ? (move.dx() > 0 ? 1 : 3) : 2;
            return StepResult.accepted(new State(state.setup(), state.tick(), state.commands() * 10 + digit,
                    state.phase()), List.of());
        }

        @Override
        public StepResult<State> advance(State state, long tick) {
            if (tick != state.tick() + 1) { throw new IllegalArgumentException("Advance exactly one tick"); }
            return StepResult.accepted(new State(state.setup(), tick, state.commands(), state.phase()), List.of());
        }

        @Override
        public StepResult<State> abort(State state, AbortReason reason) {
            if (state.phase().terminal()) { return StepResult.accepted(state, List.of()); }
            return StepResult.accepted(new State(state.setup(), state.tick(), state.commands(), GameSnapshot.Phase.ABORTED),
                    List.of(new GameDomainEvent.MatchAborted(1, reason)));
        }

        @Override
        public GameSnapshot snapshot(State state) {
            var players = state.setup().playerIds().stream()
                    .map(id -> new GameSnapshot.Player(id, state.commands(), 0, 100, 100)).toList();
            return new GameSnapshot(state.tick(), state.phase(), 1, players, List.of(), List.of());
        }
    }

    private static final String MATCH_1 = "00000000000000000000000000000001";
    private static final String MATCH_2 = "00000000000000000000000000000002";
    private static final String HASH = "ab".repeat(32);

    private static MatchSetup setup() { return setup(List.of("P1", "P2"), List.of("stage-1", "stage-2")); }

    private static MatchSetup setup(List<String> players, List<String> stages) {
        return new MatchSetup("R1", MATCH_1, "mvp-1", players, stages, 100);
    }

    private static GameModuleDriver<StubGameModule.State> driver() {
        return new GameModuleDriver<>(new StubGameModule(), setup());
    }

    private static GameModuleDriver<StubGameModule.State> started() {
        var driver = driver();
        driver.setReady("P1", true);
        driver.setReady("P2", true);
        return driver;
    }

    private static GameSnapshot view(GameModuleDriver<?> driver) { return driver.snapshot().orElseThrow(); }

    private static void expect(Class<? extends RuntimeException> type, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException failure) {
            if (type.isInstance(failure)) { return; }
            throw failure;
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
    }

    private static void pass(String message) { System.out.println("[PASS] " + message); }
}
