import java.util.ArrayList;
import java.util.List;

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
        System.out.println("ALL M0 TESTS PASSED: 7 groups (java.base only; no sockets, DB or Swing)");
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
        check(view(driver).tick() == 101 && view(driver).phase() == GameSnapshot.Phase.TRANSITION,
                "First kill belongs to tick 101");
        for (int i = 0; i < 39; i++) {
            driver.submit("P1", new GameInput.Attack(1, 0));
            check(driver.step().isEmpty(), "No early transition or attack during transition");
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
        pass("typed input limits, shared ID/reason formats, unchanged rejection, plan stage count");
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

    private static final class InputProbeModule implements GameModule<InputProbeModule.State> {
        private record State(MatchSetup setup, long tick, int commands, GameSnapshot.Phase phase) { }

        @Override
        public StepResult<State> start(MatchSetup setup) {
            return StepResult.accepted(new State(setup, setup.startTick(), 0, GameSnapshot.Phase.RUNNING),
                    List.of(new GameDomainEvent.MatchStarted(setup.playerIds(), setup.stageDefinitionIds().size())));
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
