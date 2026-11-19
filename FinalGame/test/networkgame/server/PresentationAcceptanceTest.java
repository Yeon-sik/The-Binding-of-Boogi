package networkgame.server;

import java.awt.event.ActionEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import networkgame.client.GameClient;
import networkgame.client.legacy.GameClientPanel;
import networkgame.client.legacy.WorldPresentation;
import networkgame.game.legacy.MovementInput;
import networkgame.game.legacy.PlayerState;
import networkgame.game.legacy.WorldSnapshot;
import networkgame.protocol.GameProtocol;

// v5 화면의 위치 보간과 짧은 입력, 서버 틱 동작을 함께 검증한다.
public final class PresentationAcceptanceTest {
    private PresentationAcceptanceTest() { }
    private static long ms(long value) { return value * 1_000_000L; }
    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
    }
    private static WorldSnapshot snapshot(long tick, int x) {
        return new WorldSnapshot("a".repeat(32), tick, "RUNNING", 1, 3000, 0, "0".repeat(64),
                List.of(new WorldSnapshot.Player("P1", 100, 100, 100, true, true, 0, 0, 0),
                        new WorldSnapshot.Player("P2", x, 150, 100, true, true, 0, 0, 0)),
                List.of(new WorldSnapshot.Monster("M1", x, 200, 40)),
                List.of(new WorldSnapshot.Bullet("B1", x, 250, "P1")), List.of());
    }
    private static int x(WorldSnapshot frame, String id) {
        return frame.players().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow().x();
    }

    public static void main(String[] args) throws Exception {
        Path artifacts = Path.of(args[0]); Files.createDirectories(artifacts);
        System.setProperty("networkgame.dataDir", artifacts.resolve("data").toAbsolutePath().toString());
        WorldPresentation view = new WorldPresentation();
        WorldSnapshot initial = snapshot(0, 100);
        view.accept(initial, "P1", 0);
        int baselineChanges = 0, renderedChanges = 0, previousRaw = 100, previousRendered = 100;
        int maxRawStep = 0, maxRenderedStep = 0;
        long acceptedTick = 0;
        for (long time = 0; time <= 1000; time += 16) {
            long tick = time / 100 * 2; // Reproduce the previous server's 10Hz stream.
            int rawX = 100 + (int) tick * 16;
            if (tick != acceptedTick) { view.accept(snapshot(tick, rawX), "P1", ms(time)); acceptedTick = tick; }
            int rendered = x(view.frame("P1", ms(time)), "P2");
            if (rawX != previousRaw) { baselineChanges++; }
            if (rendered != previousRendered) { renderedChanges++; }
            maxRawStep = Math.max(maxRawStep, Math.abs(rawX - previousRaw));
            maxRenderedStep = Math.max(maxRenderedStep, Math.abs(rendered - previousRendered));
            previousRaw = rawX; previousRendered = rendered;
        }
        check(renderedChanges >= 45 && maxRenderedStep <= 8, "Old 10Hz stream must render small, frequent steps");
        check(x(initial, "P2") == 100, "Presentation must not mutate authoritative state");
        System.out.printf("[PASS] 16ms sampling / 1s, same 10Hz input: position changes %d -> %d; max step %dpx -> %dpx%n",
                baselineChanges, renderedChanges, maxRawStep, maxRenderedStep);

        view.reset(); view.accept(initial, "P1", 0);
        view.direction(1, 0);
        check(x(view.frame("P1", ms(16)), "P1") > 100, "Local feedback before any server reply");
        for (long t = 32; t <= 1000; t += 16) {
            int px = x(view.frame("P1", ms(t)), "P1");
            check(px >= 100 && px <= 132, "Prediction must remain bounded during a stalled connection");
        }
        check(x(view.frame("P1", ms(1016)), "P1") == 100, "Stale prediction returns to authority");
        view.direction(0, 0);
        view.position(new PlayerState("P1", 116, 100), "P1", ms(1100));
        check(x(view.frame("P1", ms(1116)), "P1") > 100, "STATE affects displayed player before next WORLD");
        for (long t = 1132; t < 1800; t += 16) { view.frame("P1", ms(t)); }
        check(x(view.frame("P1", ms(1800)), "P1") == 116, "Correction settles without overshoot");
        WorldSnapshot ended = new WorldSnapshot("b".repeat(32), 0, "LOBBY", 0, 0, 0, "1".repeat(64),
                initial.players(), List.of(), List.of(), List.of());
        view.accept(ended, "P1", ms(2000));
        check(x(view.frame("P1", ms(2016)), "P1") == 100 && view.frame("P1", ms(2016)).bullets().isEmpty(),
                "New epoch must clear prediction and deleted entities");
        view.reset(); check(view.frame("P1", ms(2100)) == null, "Disconnect clears the presentation");
        System.out.println("[PASS] local feedback, stale-link bound, STATE path, correction, epoch reset and entity removal");

        SwingUtilities.invokeAndWait(PresentationAcceptanceTest::immediateInput);
        shortInputs();
        check(GameLoop.nextTick(0, ms(20), ms(50)) == ms(50), "20ms work fits inside the 50ms tick");
        check(GameLoop.nextTick(0, ms(140), ms(50)) == ms(190), "Slow tick skips catch-up bursts");
        check(GameLoop.nextTick(0, ms(50), ms(50)) == ms(100), "Exact deadline does not busy-loop");
        System.out.println("[PASS] schedule: 20ms work + 50ms old sleep = 70ms; new deadline = 50ms; overload skips catch-up");
        serverCadence();
        Files.writeString(artifacts.resolve("presentation-result.txt"),
                "PASS\nControlled 10Hz stream sampled every 16ms (not measured monitor FPS)\n"
                + "position changes: " + baselineChanges + " -> " + renderedChanges + "\n"
                + "maximum visual step: " + maxRawStep + " -> " + maxRenderedStep + "px\n"
                + "Immediate key press/release, bounded prediction, old-stream compatibility, server cadence passed.\n");
        System.out.println("ALL PRESENTATION TESTS PASSED; ARTIFACTS=" + artifacts.toAbsolutePath());
    }

    private static Object field(Object target, String name) throws ReflectiveOperationException {
        Field f = target.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(target);
    }
    private static void set(Object target, String name, Object value) throws ReflectiveOperationException {
        Field f = target.getClass().getDeclaredField(name); f.setAccessible(true); f.set(target, value);
    }
    private static void immediateInput() {
        GameClientPanel panel = new GameClientPanel("127.0.0.1", 1, "0".repeat(64));
        RecordingClient client = new RecordingClient();
        try {
            set(panel, "client", client); set(panel, "ready", true); set(panel, "localPlayerId", "P1");
            set(panel, "world", snapshot(0, 100));
            check(!((Timer) field(panel, "inputTimer")).isRunning(), "Input timer is deliberately stopped");
            var action = new ActionEvent(panel, ActionEvent.ACTION_PERFORMED, "test");
            panel.getActionMap().get("hold-D").actionPerformed(action);
            check(client.sent.equals(List.of("INPUT|P1|1|0")), "Key press must send before the next input timer");
            panel.getActionMap().get("hold-D").actionPerformed(action);
            check(client.sent.size() == 1, "OS auto-repeat cannot flood the server");
            panel.getActionMap().get("release-D").actionPerformed(action);
            check(client.sent.getLast().equals("INPUT|P1|0|0"), "Release sends stop immediately");
            client.sent.clear();
            check(panel.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW)
                    .get(javax.swing.KeyStroke.getKeyStroke("pressed SPACE")) == null, "Space binding removed");
            panel.getActionMap().get("hold-RIGHT").actionPerformed(action);
            check(client.sent.equals(List.of("ATTACK|P1|1|0")), "Arrow shoots right, never moves");
            panel.getActionMap().get("hold-RIGHT").actionPerformed(action);
            check(client.sent.size() == 1, "Attack OS repeats are ignored");
            set(panel, "lastFire", 0L);
            panel.getActionMap().get("hold-UP").actionPerformed(action);
            check(client.sent.getLast().equals("ATTACK|P1|0|-1"), "Last pressed arrow wins");
            set(panel, "lastFire", 0L);
            panel.getActionMap().get("release-UP").actionPerformed(action);
            check(client.sent.getLast().equals("ATTACK|P1|1|0"), "Release restores still-held direction");
            int beforeRelease = client.sent.size();
            panel.getActionMap().get("release-RIGHT").actionPerformed(action);
            check(client.sent.size() == beforeRelease, "Release all arrows stops fire");
            for (String key : List.of("LEFT", "DOWN")) {
                set(panel, "lastFire", 0L);
                panel.getActionMap().get("hold-" + key).actionPerformed(action);
                check(client.sent.getLast().equals(key.equals("LEFT") ? "ATTACK|P1|-1|0" : "ATTACK|P1|0|1"), "Arrow direction");
                panel.getActionMap().get("release-" + key).actionPerformed(action);
            }
            panel.getActionMap().get("hold-D").actionPerformed(action);
            set(panel, "lastFire", 0L);
            panel.getActionMap().get("hold-UP").actionPerformed(action);
            check(client.sent.getLast().equals("ATTACK|P1|0|-1"), "Move and fire independently");
            Method clear = GameClientPanel.class.getDeclaredMethod("clearHeldInput"); clear.setAccessible(true); clear.invoke(panel);
            check(((java.util.Set<?>) field(panel, "attackKeys")).isEmpty()
                    && ((java.util.Set<?>) field(panel, "heldKeys")).isEmpty(), "Focus cleanup clears both inputs");
            ((Timer) field(panel, "renderTimer")).start();
            panel.disconnect();
            check(!((Timer) field(panel, "renderTimer")).isRunning(), "Disconnect stops rendering timer");
            System.out.println("[PASS] Swing key press/release sends immediately with polling stopped; no repeat flood; timer cleanup");
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        finally { panel.disconnect(); }
    }

    private static void shortInputs() {
        MovementInput input = new MovementInput();
        input.update(1, 0, 10); input.update(0, 0, 10);
        check(new MovementInput.Direction(1, 0).equals(input.nextTick(10)), "Press/release in one tick still moves");
        check(input.nextTick(11) == null, "Short tap stops after one tick");
        input.update(1, 0, 20); check(input.nextTick(20) != null, "Held key starts moving");
        input.update(1, 0, 20); input.update(0, 0, 20);
        check(input.nextTick(21) == null, "Heartbeat after an applied move must not add an extra step");
        for (int i = 0; i < 100; i++) { input.update(1, 0, 30); input.update(0, 0, 30); }
        check(input.nextTick(30) != null && input.nextTick(31) == null, "Burst cannot queue extra movement");
        input.update(1, 0, 40); input.update(-1, 0, 40); input.update(0, 0, 40);
        check(new MovementInput.Direction(-1, 0).equals(input.nextTick(40)), "Latest direction wins inside one tick");
        input.update(1, 1, 50);
        for (int tick = 50; tick < 56; tick++) { check(input.nextTick(tick) != null, "Held movement continues"); }
        check(input.nextTick(56) == null && input.idle(), "Missing keepalive expires");
        System.out.println("[PASS] sub-tick tap preserved once, no extra stop step, bounded burst, latest direction and expiry");
    }
    private static final class RecordingClient extends GameClient {
        final List<String> sent = new ArrayList<>();
        RecordingClient() { super("127.0.0.1", 1, "", ignored -> { }, ignored -> { }); }
        @Override public boolean send(String message) { sent.add(message); return true; }
    }

    private static void serverCadence() throws Exception {
        List<Long> ticks = new CopyOnWriteArrayList<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        GameServer server = new GameServer("127.0.0.1", 0, 2);
        {
            Thread thread = new Thread(() -> { try { server.serve(); } catch (Throwable e) { failure.set(e); } });
            thread.start();
            try (GameClient client = new GameClient("127.0.0.1", server.port(), server.fingerprint(), message -> {
                if (message.startsWith("WORLD|")) { ticks.add(WorldSnapshot.parse(message).tick()); }
            }, ignored -> { })) {
                client.connect();
                long deadline = System.nanoTime() + ms(4000);
                while (ticks.size() < 10 && System.nanoTime() < deadline) { Thread.sleep(10); }
                check(ticks.size() >= 10, "Receive actual server snapshots");
                List<Long> unique = ticks.stream().distinct().toList();
                for (int i = 1; i < unique.size(); i++) {
                    check(unique.get(i) - unique.get(i - 1) == 1, "Every server tick is broadcast");
                }
                check(failure.get() == null, "Server is healthy");
                serverShortTap(server);
                System.out.println("[PASS] actual TLS server sends WORLD every tick (previously every two ticks)");
            } finally { server.close(); thread.join(3000); }
        }
    }

    private static void serverShortTap(GameServer server) throws ReflectiveOperationException {
        // 서버 잠금을 잡아 두 입력 사이에 게임 틱이 끼지 않도록 재현한다.
        synchronized (server) {
            Map<?, ?> players = (Map<?, ?>) field(server, "players");
            ServerReceiver peer = (ServerReceiver) players.keySet().iterator().next();
            PlayerState before = (PlayerState) players.get(peer);
            Method tick = GameServer.class.getDeclaredMethod("updateGameState"); tick.setAccessible(true);
            server.receive(peer, "INPUT|" + peer.playerId() + "|1|0");
            server.receive(peer, "INPUT|" + peer.playerId() + "|0|0");
            tick.invoke(server);
            PlayerState after = (PlayerState) players.get(peer);
            check(after.x() == before.x() + GameProtocol.STEP && after.y() == before.y(), "Server must apply sub-tick tap");
            tick.invoke(server);
            check(after.equals(players.get(peer)), "Server must stop on next tick");
            for (int i = 0; i < 100; i++) {
                server.receive(peer, "INPUT|" + peer.playerId() + "|1|1");
                server.receive(peer, "INPUT|" + peer.playerId() + "|0|0");
            }
            tick.invoke(server);
            PlayerState diagonal = (PlayerState) players.get(peer);
            check(diagonal.x() > after.x() && diagonal.y() > after.y()
                    && Math.hypot(diagonal.x() - after.x(), diagonal.y() - after.y()) <= GameProtocol.MAX_MOVE_PER_TICK,
                    "Rapid diagonal taps preserve the server speed cap");
            tick.invoke(server);
            check(diagonal.equals(players.get(peer)), "Burst cannot leave queued movement");
            server.receive(peer, "INPUT|" + peer.playerId() + "|1|0");
            server.receive(peer, "INPUT|" + peer.playerId() + "|0|0");
            server.receive(peer, "MOVE|" + peer.playerId() + "|" + diagonal.x() + "|" + diagonal.y());
            tick.invoke(server);
            check(diagonal.equals(players.get(peer)), "Explicit MOVE cancels pending directional movement");
        }
        System.out.println("[PASS] registered TLS peer: both key events before tick -> exactly one move; diagonal cap and cancellation");
    }
}
