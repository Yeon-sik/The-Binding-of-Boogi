import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class RoomModuleTest {
    private static final String FIRST = "00000000000000000000000000000001";
    private static final String SECOND = "00000000000000000000000000000002";
    private static final String THIRD = "00000000000000000000000000000003";
    private static final String FOURTH = "00000000000000000000000000000004";
    private static final GameInput ATTACK = new GameInput.Attack(1, 0);

    public static void main(String[] args) {
        check("capacity, ready cancellation and exactly one start", RoomModuleTest::readyOnce);
        check("replacement teammate requires a new ready", RoomModuleTest::replacement);
        check("ordered tick inputs, stale IDs and restart", RoomModuleTest::ticksAndRestart);
        check("leave in combat and disconnect during transition", RoomModuleTest::departures);
        check("two rooms isolate state, commands and recipients", RoomModuleTest::isolatedRooms);
        check("bounded tick input queue", RoomModuleTest::boundedQueue);
        check("start failure clears readiness without opening a match", RoomModuleTest::startFailure);
        check("tick failure discards unpublished events and keeps both rooms usable", RoomModuleTest::tickFailure);
        check("abort failure still removes the member and ends the match", RoomModuleTest::abortFailure);
        check("reconnect grace holds the seat, keeps order and expires into one abort", RoomModuleTest::reconnectGrace);
        check("presence failure aborts the match instead of hiding the error", RoomModuleTest::presenceFailure);
        System.out.println("ALL ROOM TESTS PASSED: 11 groups");
    }

    private static void readyOnce() {
        ProbeModule module = new ProbeModule(Fault.NONE);
        Fixture f = new Fixture("R1", module);
        equal(new RoomRuntime.JoinResult(RoomRuntime.Status.OK, "P1"), f.room.join(FIRST), "first join");
        equal(new RoomRuntime.JoinResult(RoomRuntime.Status.OK, "P2"), f.room.join(SECOND), "second join");
        equal(RoomRuntime.Status.ROOM_FULL, f.room.join(THIRD).status(), "waiting room capacity");
        f.ok(f.ready(FIRST, 1, true));
        f.ok(f.ready(FIRST, 2, false));
        f.ok(f.ready(SECOND, 1, true));
        f.room.step();
        equal(0, module.starts, "only one ready participant");
        equal(RoomRuntime.Status.BAD_FORMAT, f.ready(FIRST, 1, true), "lower request ID");
        equal(RoomRuntime.Status.BAD_FORMAT, f.ready(FIRST, 2, true), "repeated request ID");

        f.ok(f.ready(FIRST, 3, true));
        equal(RoomRuntime.Status.BAD_FORMAT, f.ready(FIRST, 3, true), "duplicate start request");
        equal(RoomRuntime.Status.ROOM_PLAYING, f.ready(SECOND, 2, true), "ready while playing");
        equal(RoomRuntime.Status.ROOM_PLAYING, f.room.join(THIRD).status(), "join while playing");
        equal(1, module.starts, "exactly one start call");
        equal(1L, f.eventCount(GameDomainEvent.MatchStarted.class), "exactly one start event");
        equal(List.of(FIRST, SECOND), f.latest().sessionIds(), "start recipients");
        equal(LobbySnapshot.Phase.PLAYING, f.latest().lobby().phase(), "playing lobby");
        equal(0L, f.match().snapshot().tick(), "start tick");
    }

    private static void replacement() {
        ProbeModule module = new ProbeModule(Fault.NONE);
        Fixture f = new Fixture("R1", module);
        f.room.join(FIRST);
        f.room.join(SECOND);
        f.ok(f.ready(FIRST, 1, true));
        f.room.disconnect(SECOND);
        equal("P2", f.room.join(THIRD).playerId(), "replacement takes the vacant P2 seat");
        f.ok(f.ready(THIRD, 1, true));
        equal(0, module.starts, "new teammate cannot reuse previous ready");
        f.ok(f.ready(FIRST, 2, true));
        equal(1, module.starts, "both ready for replacement roster");
    }

    private static void ticksAndRestart() {
        ProbeModule module = new ProbeModule(Fault.NONE);
        Fixture f = new Fixture("R1", module);
        String matchId = f.start(FIRST, SECOND);
        f.ok(f.input(SECOND, 2, matchId, 1));
        f.ok(f.input(FIRST, 2, matchId, 1));
        equal(List.of(), module.handled, "inputs wait for the next tick");
        f.room.step();
        equal(List.of("P2", "P1"), module.handled, "arrival order");
        equal(List.of(new GameDomainEvent.MonsterKilled(1, "M1", "P2"), new GameDomainEvent.StageCleared(1)),
                f.match().events(), "one kill and transition published together");
        equal(1L, f.match().snapshot().tick(), "snapshot from completed tick");
        f.ok(f.input(FIRST, 3, matchId, 1));
        f.room.step();
        equal(List.of("P2", "P1", "P1"), module.handled, "current stage input reaches B during transition");
        equal(List.of(), f.match().events(), "transition input does not change the game");
        for (int i = 0; i < 39; i++) { f.room.step(); }
        equal(matchId, f.match().matchId(), "match ID survives transition");
        equal(2, f.match().snapshot().stageId(), "second stage after 40 ticks");
        f.ok(f.input(FIRST, 4, matchId, 1));
        f.ok(f.input(SECOND, 3, matchId, 2));
        f.room.step();
        equal(List.of("P2", "P1", "P1", "P2"), module.handled, "old stage input never reaches B");
        equal(GameSnapshot.Phase.CLEARED, f.match().snapshot().phase(), "final phase");
        equal(42L, f.match().snapshot().tick(), "advance runs even on the finishing tick");
        f.waitingWithNobodyReady();
        int publications = f.updates.size();
        f.room.step();
        equal(publications, f.updates.size(), "terminal match produces no later tick");

        f.ok(f.ready(FIRST, 5, true));
        f.ok(f.ready(SECOND, 4, true));
        String newMatchId = f.match().matchId();
        require(!matchId.equals(newMatchId), "restart uses a new match ID");
        f.ok(f.input(FIRST, 6, matchId, 1));
        f.room.step();
        equal(List.of(), f.match().events(), "old match input produces no events");
        equal(4, module.handled.size(), "old match input never reaches B");
    }

    private static void departures() {
        ProbeModule module = new ProbeModule(Fault.NONE);
        Fixture combat = new Fixture("R1", module);
        combat.ok(combat.room.join(FIRST).status());
        combat.ok(combat.room.leave(FIRST, 1, "R1"));
        equal(List.of(), combat.latest().lobby().members(), "waiting participant can leave");
        require(combat.latest().match().isEmpty(), "waiting departure creates no match");
        String matchId = combat.start(THIRD, SECOND);
        equal("P1", combat.latest().lobby().members().getFirst().playerId(), "empty room starts again at P1");
        combat.ok(combat.input(THIRD, 2, matchId, 1));
        combat.ok(combat.room.leave(THIRD, 3, "R1"));
        combat.assertAbort(matchId, 1, GameModule.AbortReason.PLAYER_LEFT, List.of(SECOND));
        combat.room.disconnect(THIRD);
        combat.room.step();
        equal(1L, combat.eventCount(GameDomainEvent.MatchAborted.class), "leave and socket close cancel once");
        equal(List.of(), module.handled, "pending input cleared on departure");

        Fixture transition = new Fixture("R2", new ProbeModule(Fault.NONE));
        matchId = transition.start(FIRST, SECOND);
        transition.ok(transition.input(FIRST, 2, matchId, 1));
        transition.room.step();
        equal(GameSnapshot.Phase.TRANSITION, transition.match().snapshot().phase(), "in transition");
        transition.room.disconnect(SECOND);
        transition.assertAbort(matchId, 1, GameModule.AbortReason.CONNECTION_LOST, List.of(FIRST));
        transition.room.disconnect(SECOND);
        transition.room.step();
        equal(1L, transition.eventCount(GameDomainEvent.MatchAborted.class), "disconnect cancels once");
    }

    private static void isolatedRooms() {
        ProbeModule module = new ProbeModule(Fault.NONE);
        Fixture one = new Fixture("R1", module);
        Fixture two = new Fixture("R2", module);
        String firstMatch = one.start(FIRST, SECOND);
        String secondMatch = two.start(THIRD, FOURTH);
        require(!firstMatch.equals(secondMatch), "rooms use different match IDs");
        equal(RoomRuntime.Status.NOT_MEMBER, one.room.submit(FIRST, 2, "R2", firstMatch, 1, ATTACK), "wrong target room");
        equal(RoomRuntime.Status.NOT_MEMBER, two.room.submit(FIRST, 2, "R2", secondMatch, 1, ATTACK), "foreign session");
        equal(RoomRuntime.Status.BAD_FORMAT, one.input(FIRST, 2, firstMatch, 1), "reused ID after wrong target");
        one.ok(one.input(FIRST, 3, firstMatch, 1));
        int secondPublications = two.updates.size();
        one.room.step();
        equal(secondPublications, two.updates.size(), "another room gets no update");
        equal(0L, two.match().snapshot().tick(), "other room tick unchanged");
        equal(1, two.match().snapshot().monsters().size(), "other room monster unchanged");
        equal(List.of(FIRST, SECOND), one.latest().sessionIds(), "first room recipients");
        equal(List.of(THIRD, FOURTH), two.latest().sessionIds(), "second room recipients");
        two.room.step();
        equal(List.of(), two.match().events(), "foreign request never runs in the other room");
    }

    private static void boundedQueue() {
        ProbeModule module = new ProbeModule(Fault.NONE);
        Fixture f = new Fixture("R1", module);
        String matchId = f.start(FIRST, SECOND);
        long requestId = 2;
        for (int i = 0; i < RoomRuntime.MAX_PENDING_INPUTS; i++) {
            f.ok(f.room.submit(FIRST, requestId++, "R1", matchId, 1, new GameInput.Move(1, 0)));
        }
        equal(RoomRuntime.Status.OVERLOADED, f.input(FIRST, requestId++, matchId, 1), "queue overflow signal");
        f.room.step();
        equal(RoomRuntime.MAX_PENDING_INPUTS, module.handled.size(), "only admitted inputs are processed");
        f.ok(f.input(FIRST, requestId, matchId, 1));
        f.room.step();
        equal(GameSnapshot.Phase.TRANSITION, f.match().snapshot().phase(), "queue can be reused");
    }

    private static void startFailure() {
        Fixture f = new Fixture("R1", new ProbeModule(Fault.START));
        f.ok(f.room.join(FIRST).status());
        f.ok(f.room.join(SECOND).status());
        f.ok(f.ready(FIRST, 1, true));
        equal(RoomRuntime.Status.INTERNAL_ERROR, f.ready(SECOND, 1, true), "start failure response");
        f.waitingWithNobodyReady();
        require(f.updates.stream().allMatch(update -> update.match().isEmpty()), "failed start never publishes a match");
        int publications = f.updates.size();
        f.room.step();
        equal(publications, f.updates.size(), "failed start leaves no active state");
        f.ok(f.ready(FIRST, 2, true));
        f.ok(f.ready(SECOND, 2, true));
        equal(1L, f.eventCount(GameDomainEvent.MatchStarted.class), "room can retry after a failed start");
    }

    private static void tickFailure() {
        ProbeModule module = new ProbeModule(Fault.ADVANCE);
        Fixture broken = new Fixture("R1", module);
        Fixture healthy = new Fixture("R2", module);
        String failedMatch = broken.start(FIRST, SECOND);
        String otherMatch = healthy.start(THIRD, FOURTH);
        broken.ok(broken.input(FIRST, 2, failedMatch, 1));
        broken.room.step();
        broken.assertAbort(failedMatch, 1, GameModule.AbortReason.INTERNAL_ERROR, List.of(FIRST, SECOND));
        equal(0L, broken.match().snapshot().tick(), "fallback uses last completed tick");
        equal(1, broken.match().snapshot().monsters().size(), "unpublished kill was discarded");
        broken.room.step();
        equal(1L, broken.eventCount(GameDomainEvent.MatchAborted.class), "internal abort occurs once");

        healthy.ok(healthy.input(THIRD, 2, otherMatch, 1));
        healthy.room.step();
        equal(GameSnapshot.Phase.TRANSITION, healthy.match().snapshot().phase(), "other room keeps advancing");
        broken.ok(broken.ready(FIRST, 3, true));
        broken.ok(broken.ready(SECOND, 2, true));
        require(!failedMatch.equals(broken.match().matchId()), "connected players can start again");
    }

    private static void abortFailure() {
        Fixture f = new Fixture("R1", new ProbeModule(Fault.ABORT));
        String matchId = f.start(FIRST, SECOND);
        f.ok(f.room.leave(FIRST, 2, "R1"));
        f.assertAbort(matchId, 1, GameModule.AbortReason.INTERNAL_ERROR, List.of(SECOND));
        equal(RoomRuntime.Status.NOT_MEMBER, f.ready(FIRST, 3, true), "leaving session was removed");
    }

    private static void reconnectGrace() {
        ProbeModule module = new ProbeModule(Fault.NONE);
        Fixture f = new Fixture("R1", module);
        f.ok(f.room.join(FIRST).status());
        require(!f.room.suspend(FIRST), "a waiting seat is not held");
        equal(List.of(), f.latest().lobby().members(), "waiting disconnect removes the member");

        String matchId = f.start(SECOND, THIRD);
        f.ok(f.input(SECOND, 2, matchId, 1));
        int publications = f.updates.size();
        require(f.room.suspend(SECOND), "match seat is held");
        require(f.room.suspend(SECOND), "repeated suspension is harmless");
        require(f.room.away(SECOND) && !f.room.away(THIRD), "only the dropped seat is away");
        equal(publications, f.updates.size(), "suspension publishes no lobby or match change");
        equal(List.of("P1:away"), module.presence, "the module sees the held P1 seat once");
        f.room.step();
        equal(List.of(), module.handled, "the dropped connection's queued input is discarded");
        equal(GameSnapshot.Phase.RUNNING, f.match().snapshot().phase(), "the match keeps running");
        equal(RoomRuntime.Status.NOT_MEMBER, f.input(SECOND, 3, matchId, 1), "the old session cannot act");

        require(!f.room.resume(SECOND, THIRD), "a live session cannot take another seat");
        require(!f.room.resume(THIRD, FOURTH), "a present seat cannot be taken");
        require(f.room.resume(SECOND, FOURTH), "the new session takes the held seat");
        require(!f.room.away(FOURTH), "resumed seat is present");
        equal(List.of(FOURTH, THIRD), f.latest().sessionIds(), "seat order is kept for the new session");
        equal(List.of("P1", "P2"), f.latest().lobby().members().stream().map(LobbySnapshot.Member::playerId).toList(),
                "player IDs are kept");
        equal(LobbySnapshot.Phase.PLAYING, f.latest().lobby().phase(), "the match is still playing");
        equal(List.of("P1:away", "P1:back"), module.presence, "the module sees P1 return");
        f.ok(f.input(FOURTH, 1, matchId, 1));
        f.room.step();
        equal(List.of("P1"), module.handled, "request IDs restart and control the same player");

        require(f.room.suspend(THIRD), "the other seat can also be held");
        f.room.disconnect(THIRD);
        f.assertAbort(matchId, 1, GameModule.AbortReason.CONNECTION_LOST, List.of(FOURTH));
        f.room.disconnect(THIRD);
        f.room.step();
        equal(1L, f.eventCount(GameDomainEvent.MatchAborted.class), "grace expiry cancels once");
        f.ok(f.room.join(FIRST).status());
        f.ok(f.ready(FIRST, 1, true));
        f.ok(f.ready(FOURTH, 2, true));
        require(!matchId.equals(f.match().matchId()), "the resumed player can start a new match");
    }

    private static void presenceFailure() {
        Fixture f = new Fixture("R1", new ProbeModule(Fault.PRESENCE));
        String matchId = f.start(FIRST, SECOND);
        require(f.room.suspend(FIRST), "the seat is still held for the result screen");
        f.assertAbort(matchId, 1, GameModule.AbortReason.INTERNAL_ERROR, List.of(FIRST, SECOND));
        require(f.room.resume(FIRST, THIRD), "the player can return to the waiting room");
        equal(List.of(THIRD, SECOND), f.latest().sessionIds(), "returned seat receives the lobby");
    }

    private enum Fault { NONE, START, ADVANCE, ABORT, PRESENCE }

    private static final class ProbeModule implements GameModule<StubGameModule.State> {
        private final StubGameModule stub = new StubGameModule();
        private final List<String> handled = new ArrayList<>();
        private final List<String> presence = new ArrayList<>();
        private Fault fault;
        private int starts;

        private ProbeModule(Fault fault) { this.fault = fault; }

        @Override public StepResult<StubGameModule.State> start(MatchSetup setup) {
            starts++;
            failAt(Fault.START, setup);
            return stub.start(setup);
        }

        @Override public StepResult<StubGameModule.State> handle(StubGameModule.State state,
                ActorContext actor, GameInput input) {
            handled.add(actor.playerId());
            return stub.handle(state, actor, input);
        }

        @Override public StepResult<StubGameModule.State> advance(StubGameModule.State state, long nextTick) {
            failAt(Fault.ADVANCE, state.setup());
            return stub.advance(state, nextTick);
        }

        @Override public StepResult<StubGameModule.State> abort(StubGameModule.State state, AbortReason reason) {
            failAt(Fault.ABORT, state.setup());
            return stub.abort(state, reason);
        }

        @Override public StepResult<StubGameModule.State> presence(StubGameModule.State state,
                ActorContext actor, boolean away) {
            failAt(Fault.PRESENCE, state.setup());
            presence.add(actor.playerId() + (away ? ":away" : ":back"));
            return StepResult.accepted(state, List.of());
        }

        @Override public GameSnapshot snapshot(StubGameModule.State state) { return stub.snapshot(state); }

        private void failAt(Fault operation, MatchSetup setup) {
            if (fault == operation && setup.roomId().equals("R1")) {
                fault = Fault.NONE;
                throw new IllegalStateException("Injected " + operation + " failure");
            }
        }
    }

    private static final class Fixture {
        private final List<RoomRuntime.Update> updates = new ArrayList<>();
        private final String roomId;
        private final RoomRuntime<StubGameModule.State> room;

        private Fixture(String roomId, ProbeModule module) {
            this.roomId = roomId;
            room = new RoomRuntime<>(roomId, module, StubGameModule.PLAN, updates::add);
        }

        private String start(String first, String second) {
            ok(room.join(first).status());
            ok(room.join(second).status());
            ok(ready(first, 1, true));
            ok(ready(second, 1, true));
            return match().matchId();
        }

        private RoomRuntime.Status ready(String sessionId, long requestId, boolean ready) {
            return room.setReady(sessionId, requestId, roomId, ready);
        }

        private RoomRuntime.Status input(String sessionId, long requestId, String matchId, int stageId) {
            return room.submit(sessionId, requestId, roomId, matchId, stageId, ATTACK);
        }

        private RoomRuntime.Update latest() { return updates.getLast(); }
        private RoomRuntime.MatchUpdate match() { return latest().match().orElseThrow(); }

        private long eventCount(Class<? extends GameDomainEvent> type) {
            return updates.stream().flatMap(update -> update.match().stream())
                    .flatMap(update -> update.events().stream()).filter(type::isInstance).count();
        }

        private void waitingWithNobodyReady() {
            equal(LobbySnapshot.Phase.WAITING, latest().lobby().phase(), "waiting after match ends");
            require(latest().lobby().members().stream().noneMatch(LobbySnapshot.Member::ready), "readiness reset");
        }

        private void assertAbort(String matchId, int stageId, GameModule.AbortReason reason, List<String> recipients) {
            equal(matchId, match().matchId(), "aborted match ID");
            equal(List.of(new GameDomainEvent.MatchAborted(stageId, reason)), match().events(), "single abort event");
            equal(GameSnapshot.Phase.ABORTED, match().snapshot().phase(), "aborted snapshot");
            equal(recipients, latest().sessionIds(), "abort recipients");
            waitingWithNobodyReady();
        }

        private void ok(RoomRuntime.Status status) { equal(RoomRuntime.Status.OK, status, "request accepted"); }
    }

    private static void check(String name, Runnable test) {
        test.run();
        System.out.println("[PASS] " + name);
    }

    private static void require(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
    }

    private static void equal(Object expected, Object actual, String message) {
        require(Objects.equals(expected, actual), message + " (expected " + expected + ", got " + actual + ")");
    }
}
