import java.awt.Component;
import java.awt.Container;
import java.awt.DefaultKeyboardFocusManager;
import java.awt.Graphics2D;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/** 실제 Swing 키 바인딩·표시·로컬 모듈 연결을 headless 환경에서 검사한다. */
public final class MvpGameScreenTest {
    private MvpGameScreenTest() { }

    public static void main(String[] args) throws Exception {
        Path artifacts = Files.createTempDirectory(Files.createDirectories(Path.of("build/mvp-screen")), "screens-");
        SwingUtilities.invokeAndWait(() -> {
            identityAndLobby();
            keyboardAndRefresh();
            focusAndQueueFailure();
            boundariesAndResults();
            interpolationAndStaleFrames();
            movementBetweenSnapshots();
            localPreview();
            localInertia();
            chatTracking(artifacts);
            chatCollapse(artifacts);
            render(artifacts);
        });
        expect(IllegalStateException.class, MvpGameScreen::new);
        System.out.println("ALL MVP SCREEN TESTS PASSED: 11 groups (headless Swing; no server)");
        System.out.println("SCREEN_ARTIFACTS=" + artifacts.toAbsolutePath());
    }

    private static void identityAndLobby() {
        Harness h = harness("P2");
        JComponent root = h.screen.component();
        check(root == h.screen.component(), "Stable component for A to attach");
        h.screen.showNames(java.util.Map.of("P1", "친구", "P2", "상상부기"));
        h.screen.showLobby(lobby(LobbySnapshot.Phase.WAITING));
        key(h.screen, KeyEvent.VK_W, false);
        check(h.sent.isEmpty(), "No game input while waiting");
        check(label(root, "selfLabel").contains("상상부기") && label(root, "lobbyLabel").contains("친구"), "Local identity and lobby members");
        h.screen.showLobby(lobby(LobbySnapshot.Phase.PLAYING));
        h.screen.showGame(verified(10, 3, 1, GameSnapshot.Phase.RUNNING, match(1), 100, 80));
        check(label(root, "healthLabel").contains("100 / 100"), "Self P2 health, not P1 health");
        check(label(root, "stageLabel").equals("STAGE 1") && label(root, "phaseLabel").equals("플레이 중"), "Stage and phase display");
        h.screen.leaveRoom();
        pass("identity, lobby, HUD and stable component");
    }

    private static void keyboardAndRefresh() {
        Harness h = active();
        key(h.screen, KeyEvent.VK_W, false);
        key(h.screen, KeyEvent.VK_D, false);
        key(h.screen, KeyEvent.VK_D, false);
        key(h.screen, KeyEvent.VK_W, true);
        key(h.screen, KeyEvent.VK_D, true);
        check(h.sent.equals(List.of(new GameInput.Move(0, -1), new GameInput.Move(1, -1),
                new GameInput.Move(1, 0), new GameInput.Move(0, 0))), "Immediate WASD, diagonal and stop; ignore OS repeats");
        h.sent.clear();
        key(h.screen, KeyEvent.VK_UP, false);
        key(h.screen, KeyEvent.VK_RIGHT, false);
        key(h.screen, KeyEvent.VK_RIGHT, true);
        key(h.screen, KeyEvent.VK_UP, true);
        check(h.sent.equals(List.of(new GameInput.Attack(0, -1), new GameInput.Attack(1, 0),
                new GameInput.Attack(0, -1))), "Latest held arrow wins and release restores the other arrow");
        h.sent.clear();
        key(h.screen, KeyEvent.VK_S, false);
        key(h.screen, KeyEvent.VK_LEFT, false);
        h.sent.clear();
        h.time.set(49_000_000L); h.screen.pulse();
        check(h.sent.isEmpty(), "No input flooding between fifty-ms refreshes");
        h.time.set(50_000_000L); h.screen.pulse();
        check(h.sent.equals(List.of(new GameInput.Move(0, 1))), "Movement refreshes before the attack interval");
        h.time.set(100_000_000L); h.screen.pulse();
        h.time.set(149_000_000L); h.screen.pulse();
        check(h.sent.equals(List.of(new GameInput.Move(0, 1), new GameInput.Move(0, 1))), "Held attack waits for its own interval");
        h.time.set(150_000_000L); h.screen.pulse();
        check(h.sent.equals(List.of(new GameInput.Move(0, 1), new GameInput.Move(0, 1),
                new GameInput.Move(0, 1), new GameInput.Attack(-1, 0))), "Held fire refreshes every third movement interval");
        h.screen.leaveRoom();
        pass("actual Swing key bindings and bounded held-input refresh");
    }

    private static void focusAndQueueFailure() {
        Harness h = active();
        key(h.screen, KeyEvent.VK_D, false);
        Component arena = find(h.screen.component(), "gameArena");
        for (var listener : arena.getFocusListeners()) { listener.focusLost(new FocusEvent(arena, FocusEvent.FOCUS_LOST)); }
        check(h.sent.getLast().equals(new GameInput.Move(0, 0)), "Focus loss immediately sends stop");
        int count = h.sent.size(); h.time.set(100_000_000L); h.screen.pulse();
        check(h.sent.size() == count, "Lost focus clears held keys");
        KeyboardFocusManager original = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        FocusManager focus = new FocusManager();
        try {
            KeyboardFocusManager.setCurrentKeyboardFocusManager(focus);
            focus.focus(new JTextField());
            key(h.screen, KeyEvent.VK_W, false);
            check(h.sent.size() == count, "Typing in A's text fields cannot move the character");
        } finally {
            focus.focus(null);
            KeyboardFocusManager.setCurrentKeyboardFocusManager(original);
        }
        h.screen.leaveRoom();
        MvpGameScreen failed = new MvpGameScreen(() -> 0, false);
        List<GameInput> rejected = new ArrayList<>();
        failed.enterRoom("P1", input -> { rejected.add(input); return false; });
        failed.showLobby(lobby(LobbySnapshot.Phase.PLAYING));
        failed.showGame(verified(10, 3, 1, GameSnapshot.Phase.RUNNING, match(1), 100, 80));
        key(failed, KeyEvent.VK_D, false);
        failed.pulse();
        check(rejected.size() == 1 && label(failed.component(), "inputLabel").contains("전달"), "Queue failure is visible and does not retry stale keys");
        failed.leaveRoom();
        pass("focus loss, text-entry protection and sink failure");
    }

    private static void boundariesAndResults() {
        Harness h = active();
        key(h.screen, KeyEvent.VK_D, false);
        key(h.screen, KeyEvent.VK_RIGHT, false);
        h.screen.showGame(verified(11, 5, 1, GameSnapshot.Phase.TRANSITION, match(1), 120, 80));
        h.sent.clear(); h.time.set(100_000_000L); h.screen.pulse();
        key(h.screen, KeyEvent.VK_W, false);
        check(h.sent.isEmpty(), "No movement or attack during transition");
        h.screen.showGame(verified(51, 7, 2, GameSnapshot.Phase.RUNNING, match(1), 80, 80));
        h.time.set(200_000_000L); h.screen.pulse();
        check(h.sent.isEmpty(), "Held keys from stage one do not restart in stage two");
        h.screen.showGame(verified(52, 8, 2, GameSnapshot.Phase.RUNNING, match(1), 80, 0));
        key(h.screen, KeyEvent.VK_RIGHT, false);
        check(h.sent.isEmpty() && label(h.screen.component(), "healthLabel").contains("0 / 100"), "Dead self cannot attack");
        for (GameSnapshot.Phase phase : List.of(GameSnapshot.Phase.CLEARED, GameSnapshot.Phase.FAILED, GameSnapshot.Phase.ABORTED)) {
            h.screen.showGame(verified(0, 3, 1, phase, match(phase.ordinal() + 2), 80, 80));
            key(h.screen, KeyEvent.VK_W, false);
            check(h.sent.isEmpty(), "No inputs after " + phase);
        }
        h.screen.showLobby(lobby(LobbySnapshot.Phase.WAITING));
        check(label(h.screen.component(), "phaseLabel").equals("경기 취소"), "Lobby update preserves final result");
        h.screen.leaveRoom();
        h.screen.showGame(verified(100, 50, 1, GameSnapshot.Phase.RUNNING, match(1), 300, 100));
        h.time.set(300_000_000L); h.screen.pulse(); key(h.screen, KeyEvent.VK_W, false);
        check(h.sent.isEmpty() && h.screen.displayedGame() == null && label(h.screen.component(), "selfLabel").contains("—"),
                "Leave discards late snapshots, rendering and sink use");
        pass("transition, death, results and leave clear input state");
    }

    private static void interpolationAndStaleFrames() {
        Harness h = active();
        h.screen.showGame(verified(11, 3, 1, GameSnapshot.Phase.RUNNING, match(1), 132, 80));
        check(player(h.screen.displayedGame(), "P1").x() == 100, "Begin interpolation at previous position");
        h.time.set(25_000_000L);
        check(player(h.screen.displayedGame(), "P1").x() == 116, "Intermediate visual frame between server snapshots");
        h.screen.showGame(verified(9, 3, 1, GameSnapshot.Phase.RUNNING, match(1), 500, 80));
        check(player(h.screen.displayedGame(), "P1").x() == 116, "Older ticks do not rewind display");
        h.screen.showGame(verified(12, 7, 2, GameSnapshot.Phase.RUNNING, match(1), 60, 80));
        check(player(h.screen.displayedGame(), "P1").x() == 60, "Stage change snaps instead of interpolating across rooms");
        h.screen.showGame(verified(12, 8, 2, GameSnapshot.Phase.ABORTED, match(1), 60, 80));
        check(label(h.screen.component(), "phaseLabel").equals("경기 취소"), "Same-tick abort with a newer event sequence is displayed");
        h.screen.showGame(verified(0, 3, 1, GameSnapshot.Phase.RUNNING, match(2), 300, 100));
        check(player(h.screen.displayedGame(), "P1").x() == 300, "New match clears old interpolation");
        h.screen.leaveRoom();
        pass("display interpolation, stale frames and same-tick terminal events");
    }

    private static void movementBetweenSnapshots() {
        Harness h = active();
        key(h.screen, KeyEvent.VK_D, false);
        var positions = new ArrayList<Integer>();
        for (int ms = 16; ms <= 96; ms += 16) {
            h.time.set(ms * 1_000_000L);
            positions.add(player(h.screen.displayedGame(), "P1").x());
            check(player(h.screen.displayedGame(), "P2").x() == 180, "Local keys cannot predict a teammate");
        }
        System.out.println("Local X before the next snapshot (16 ms intervals): " + positions);
        int previous = 100;
        for (int x : positions) {
            check(x > previous && x - previous <= 6, "The next frame moves smoothly on an accepted keypress");
            previous = x;
        }
        h.screen.showGame(verified(12, 3, 1, GameSnapshot.Phase.RUNNING, match(1), 124, 80));
        check(player(h.screen.displayedGame(), "P1").x() == previous, "A late authority update does not jump on arrival");
        h.time.set(400_000_000L);
        int stalled = player(h.screen.displayedGame(), "P1").x();
        h.time.set(800_000_000L);
        check(stalled <= previous + MvpGameRules.INPUT_TTL * MvpGameRules.MOVE_SPEED && player(h.screen.displayedGame(), "P1").x() == stalled,
                "A stalled connection cannot run the player away from the verified position");
        key(h.screen, KeyEvent.VK_D, true);
        h.screen.showGame(verified(13, 3, 1, GameSnapshot.Phase.RUNNING, match(1), 144, 80));
        h.time.set(1_400_000_000L);
        check(player(h.screen.displayedGame(), "P1").x() == 144, "Released movement resolves to the server position");
        h.screen.leaveRoom();
        var start = new GameSnapshot.Player("P1", 178, 100, 100, 100);
        var wall = new MvpLocalMotion(178, 100, start, MvpRoomGrid.DUNGEON, MvpRoomTemplate.TWO_PILLARS, 0, 0);
        wall.input(1, 1, 0);
        wall.advance(50_000_000L);
        check(wall.x() == 182 && wall.y() == 108, "The first dungeon tick consumes the four-pixel gap and slides along the pillar");
        wall.input(0, 0, 50_000_000L);
        wall.advance(66_000_000L);
        check(wall.y() == 109, "Releasing the key carries the same braking momentum as the server");
        wall.input(-1, 0, 66_000_000L);
        wall.advance(82_000_000L);
        check(wall.x() < 182, "The next frame reflects a change of direction away from the wall");
        Harness jitter = active();
        jitter.time.set(48_000_000L);
        key(jitter.screen, KeyEvent.VK_D, false);
        int priorX = 100, updates = 0;
        for (int ms = 64; ms <= 352; ms += 16) {
            jitter.time.set(ms * 1_000_000L);
            if (List.of(128, 160, 240, 256, 336).contains(ms)) {
                updates++;
                jitter.screen.showGame(verified(10 + updates, 3, 1, GameSnapshot.Phase.RUNNING,
                        match(1), 100 + updates * 16, 80));
            }
            int x = player(jitter.screen.displayedGame(), "P1").x();
            check(x > priorX && x - priorX <= 8, "Holding D through irregular packets keeps advancing each frame");
            priorX = x;
        }
        jitter.screen.leaveRoom();
        sustainedDungeonMotion();
        pass("immediate local motion, delayed snapshots, bounded prediction and stop");
    }

    private static void sustainedDungeonMotion() {
        var player = new GameSnapshot.Player("P1", 100, 100, 100, 100);
        var local = new MvpLocalMotion(100, 100, player, MvpRoomGrid.DUNGEON, MvpRoomTemplate.OPEN, 0, 0);
        local.input(1, 0, 0);
        int lastX = 100;
        for (int ms = 10; ms <= 800; ms += 10) {
            long now = ms * 1_000_000L;
            // 연속 이동 중 네 틱을 모아 받는 구간을 포함한다.
            if (ms % 50 == 0 && (ms < 300 || ms >= 500)) {
                int x = 100 + MvpGameRules.MOVE_SPEED * (ms / 50) - 5;
                local.confirm(new GameSnapshot.Player("P1", x, 100, 100, 100), now);
            }
            local.advance(now);
            int step = local.x() - lastX;
            check(ms <= 100 || step == 3 || step == 4, "Holding D keeps 320 units/s through a 250 ms snapshot gap");
            lastX = local.x();
        }
        local.input(-1, 0, 800_000_000L);
        local.advance(850_000_000L);
        check(local.x() == lastX + 6, "A reversal carries six units of forward momentum on the server and client");
        local.advance(900_000_000L);
        check(local.x() == lastX + 2, "The following turn tick reverses direction");
        for (int ms = 950; ms <= 2200; ms += 50) {
            local.confirm(new GameSnapshot.Player("P1", lastX, 100, 100, 100), ms * 1_000_000L);
        }
        check(local.x() == lastX, "A continuously held key still converges if the server denies movement");
    }

    private static void localPreview() {
        AtomicLong time = new AtomicLong();
        MvpGameScreen screen = new MvpGameScreen(time::get, false);
        MvpLocalPreview.Session local = new MvpLocalPreview.Session(screen, false);
        local.restart();
        key(screen, KeyEvent.VK_RIGHT, false);
        List<GameDomainEvent> events = new ArrayList<>();
        for (int i = 0; i < 70 && local.snapshot().phase() == GameSnapshot.Phase.RUNNING; i++) {
            time.addAndGet(50_000_000L); screen.pulse(); events.addAll(local.step());
        }
        check(events.stream().anyMatch(GameDomainEvent.MonsterKilled.class::isInstance)
                && local.snapshot().phase() == GameSnapshot.Phase.TRANSITION, "Actual screen keys kill a monster through the local driver");
        for (int i = 0; i < 40; i++) { time.addAndGet(50_000_000L); screen.pulse(); local.step(); }
        check(local.snapshot().stageId() == 2 && label(screen.component(), "stageLabel").equals("STAGE 2"), "Local stage transition reaches the screen");
        local.select("P2");
        screen.showNames(java.util.Map.of("P1", "친구", "P2", "상상부기"));
        int y = player(local.snapshot(), "P2").y();
        key(screen, KeyEvent.VK_W, false);
        local.step();
        check(player(local.snapshot(), "P2").y() < y && label(screen.component(), "selfLabel").contains("상상부기"), "Switching actor controls P2 instead of P1");
        GameSnapshot paused = local.snapshot();
        local.setPaused(true);
        key(screen, KeyEvent.VK_RIGHT, false);
        check(local.step().isEmpty() && local.snapshot().equals(paused), "Pause stops game time and rejects new input");
        local.setPaused(false); local.step();
        check(player(local.snapshot(), "P2").y() == player(paused, "P2").y() && local.snapshot().bullets().isEmpty(),
                "Paused movement and attacks are not replayed on resume");
        local.restart(); local.step();
        check(local.snapshot().stageId() == 1 && player(local.snapshot(), "P2").y() == 100, "Restart removes old held input");
        screen.leaveRoom();
        pass("screen -> fake sink -> real game module -> rendered game state");
    }

    private static void localInertia() {
        AtomicLong time = new AtomicLong();
        MvpGameScreen screen = new MvpGameScreen(time::get, false);
        MvpLocalPreview.Session local = new MvpLocalPreview.Session(screen);
        local.restart();
        key(screen, KeyEvent.VK_D, false);
        for (int i = 0; i < 3; i++) { time.addAndGet(50_000_000L); local.step(); }
        int releaseX = player(local.snapshot(), "P1").x();
        int walkingFrame = screen.displayedPose("P1").walkFrame();
        key(screen, KeyEvent.VK_D, true);
        check(walkingFrame >= 0 && screen.displayedPose("P1").walkFrame() == walkingFrame,
                "Releasing the key preserves the active gait into the coast");
        time.addAndGet(50_000_000L);
        local.step();
        check(player(local.snapshot(), "P1").x() > releaseX && screen.displayedPose("P1").walkFrame() >= 0,
                "The actual preview follows the braking motion after a D key release");
        for (int i = 0; i < 3; i++) { time.addAndGet(50_000_000L); local.step(); }
        check(player(local.snapshot(), "P1").x() == releaseX + 9 && screen.displayedPose("P1").walkFrame() == -1,
                "The preview returns to idle as soon as the server motion stops");
        key(screen, KeyEvent.VK_D, false);
        for (int i = 0; i < 3; i++) { time.addAndGet(50_000_000L); local.step(); }
        key(screen, KeyEvent.VK_A, false);
        key(screen, KeyEvent.VK_D, true);
        int turnX = player(local.snapshot(), "P1").x();
        time.addAndGet(50_000_000L);
        local.step();
        check(player(local.snapshot(), "P1").x() > turnX
                        && screen.displayedPose("P1").facing() == MvpPlayerAnimation.Facing.RIGHT,
                "During reversal the preview faces the direction of the carry");
        time.addAndGet(50_000_000L);
        local.step();
        check(screen.displayedPose("P1").facing() == MvpPlayerAnimation.Facing.LEFT,
                "The preview turns when the player's motion actually reverses");
        screen.leaveRoom();
        pass("dungeon preview keys and gait follow braking and reversals");
    }

    private static void render(Path artifacts) {
        Harness h = active();
        save(h.screen, artifacts.resolve("playing.png"));
        var layout = new DungeonLayout(List.of(new DungeonLayout.Cell("START", DungeonLayout.Kind.START, 1, 1, -1),
                new DungeonLayout.Cell("FIGHT_1", DungeonLayout.Kind.NORMAL, 1, 0, 0, "TWO_PILLARS"),
                new DungeonLayout.Cell("BOSS", DungeonLayout.Kind.BOSS, 2, 0, 1)));
        var dungeon = GameSnapshot.Dungeon.beginStage(new GameSnapshot.RoomVisit("START", 1), null, layout).clearCurrent();
        var size = MvpRoomGrid.DUNGEON;
        var nearDoor = new GameSnapshot(10, GameSnapshot.Phase.RUNNING, 1,
                List.of(new GameSnapshot.Player("P1", size.centerX() - MvpGameRules.PLAYER_SIZE / 2, 0, 100, 100),
                        new GameSnapshot.Player("P2", size.width() - MvpGameRules.PLAYER_SIZE,
                                size.height() - MvpGameRules.PLAYER_SIZE, 100, 100)),
                List.of(), List.of(), dungeon);
        h.screen.showGame(new VerifiedSnapshot(1, "R1", match(2), MvpGameModule.RANDOM_PLAN.rulesVersion(), 4, "0".repeat(64), nearDoor));
        save(h.screen, artifacts.resolve("near-door.png"));
        chatDisplay(h, artifacts);
        var spawn = MvpRoomTemplate.TWO_PILLARS.monsterSpawns().getFirst();
        var combatRoom = new GameSnapshot(11, GameSnapshot.Phase.RUNNING, 1,
                List.of(new GameSnapshot.Player("P1", 112, 232, 100, 100), new GameSnapshot.Player("P2", 184, 232, 100, 100)),
                List.of(new GameSnapshot.Monster("M1", MvpNyangAttack.KIND_ID, spawn.centerX(), spawn.centerY(), 40, 40)),
                List.of(), dungeon.enter(new GameSnapshot.RoomVisit("FIGHT_1", 2)));
        h.screen.showGame(new VerifiedSnapshot(1, "R1", match(2), MvpGameModule.RANDOM_PLAN.rulesVersion(), 6, "0".repeat(64), combatRoom));
        save(h.screen, artifacts.resolve("room-grid.png"));
        h.screen.showGame(verified(11, 5, 1, GameSnapshot.Phase.TRANSITION, match(1), 100, 80));
        save(h.screen, artifacts.resolve("transition.png"));
        h.screen.showGame(verified(12, 8, 2, GameSnapshot.Phase.CLEARED, match(1), 100, 80));
        save(h.screen, artifacts.resolve("cleared.png"));
        h.screen.leaveRoom();
        save(h.screen, artifacts.resolve("waiting.png"));
        pass("rendered actual Swing component with tiled walls, a monster spawn and players near the room edges");
    }

    private static void chatDisplay(Harness h, Path artifacts) {
        List<String> outgoing = new ArrayList<>();
        h.screen.enableChat(text -> outgoing.add(text));
        key(h.screen, KeyEvent.VK_W, false);
        key(h.screen, KeyEvent.VK_ENTER, false);
        check(h.sent.getLast().equals(new GameInput.Move(0, 0)), "opening chat ends held movement");
        JComponent root = h.screen.component();
        JTextField input = (JTextField) find(root, "gameChatInput");
        check(input.isVisible(), "Enter expands the approved chat input");
        int inputsBeforeTyping = h.sent.size();
        key(h.screen, KeyEvent.VK_D, false); key(h.screen, KeyEvent.VK_UP, false);
        key(h.screen, KeyEvent.VK_TAB, false); key(h.screen, KeyEvent.VK_TAB, true);
        h.screen.pulse();
        check(h.sent.size() == inputsBeforeTyping && !h.screen.mapExpanded(), "Typing blocks local movement, attacks and map keys");
        input.setText("  함께 가요  ");
        input.postActionEvent();
        check(outgoing.equals(List.of("함께 가요")) && input.getText().isEmpty(), "Enter sends the composed chat");

        check(!input.isVisible(), "Successful sending folds the chat back to the passive panel");
        h.screen.enableChat(text -> false);
        key(h.screen, KeyEvent.VK_ENTER, false);
        input.setText("전송할 문장"); input.postActionEvent();
        check(input.isVisible() && input.getText().equals("전송할 문장"), "Rejected sends keep the draft and compose panel");
        input.getActionMap().get("close-chat").actionPerformed(new java.awt.event.ActionEvent(input, 0, "close-chat"));
        check(!input.isVisible() && input.getText().equals("전송할 문장"), "Esc folds chat while preserving the unsent draft");
        layout(root);
        JComponent arena = (JComponent) find(root, "gameArena");
        BufferedImage before = renderComponent(arena);
        for (int i = 1; i <= 6; i++) { h.screen.showChat("P2", "채팅 기록 " + i); }
        h.screen.showChat("P1", "문이 열렸어요. ".repeat(10));
        BufferedImage shown = renderComponent(arena);
        check(!sameUpperArena(before, shown), "the bubble renders above the player at the upper door");
        save(h.screen, artifacts.resolve("chat.png"));

        h.time.set(4_000_000_000L);
        check(sameUpperArena(before, renderComponent(arena)), "the speech bubble disappears after four seconds");
        pass("game chat input, bubble above the player and expiry");
    }

    private static void chatCollapse(Path artifacts) {
        Harness h = harness("P1");
        h.screen.enableChat(text -> true);
        JComponent root = h.screen.component();
        root.setSize(root.getPreferredSize());
        layout(root);
        JButton toggle = (JButton) find(root, "gameChat-toggle");
        JButton collapse = (JButton) find(root, "gameChat-collapse");
        JButton send = (JButton) find(root, "gameChat-send");
        JTextField input = (JTextField) find(root, "gameChatInput");
        JComponent footer = (JComponent) input.getParent();
        MouseEvent hover = new MouseEvent(footer, MouseEvent.MOUSE_MOVED, 0, 0, 5, 5, 0, false);
        h.screen.showChat("P2", "접기 전 대화");
        int previewHeight = footer.getHeight();
        check(collapse.isVisible() && !input.isVisible(), "The passive preview can be collapsed directly");
        collapse.doClick(0);
        check(toggle.isVisible() && toggle.getText().startsWith("+") && !collapse.isVisible()
                && !input.isVisible() && !send.isVisible(), "Only the plus button remains when collapsed");
        check(footer.getHeight() < previewHeight && footer.getToolTipText(hover) == null,
                "Collapsing removes the message area and its history tooltip");
        h.screen.showChat("P1", "접힌 동안 받은 대화");
        check(footer.getToolTipText(hover) == null && toggle.isVisible(), "Incoming messages do not expand the chat");
        save(h.screen, artifacts.resolve("chat-collapsed.png"));

        toggle.doClick(0);
        check(input.isVisible() && collapse.isVisible() && !toggle.isVisible(), "Clicking plus opens the composer");
        String history = footer.getToolTipText(hover);
        check(history.contains("접기 전 대화") && history.contains("접힌 동안 받은 대화")
                && history.indexOf("접기 전 대화") < history.indexOf("접힌 동안 받은 대화"),
                "The reopened panel displays messages from before and during collapse in order");
        input.setText("작성 중인 문장");
        collapse.doClick(0);
        key(h.screen, KeyEvent.VK_ENTER, false);
        check(input.isVisible() && input.getText().equals("작성 중인 문장"),
                "Enter reopens the composer with its unsent draft");
        h.screen.leaveRoom();
        check(!footer.isVisible() && input.getText().isEmpty(), "Leaving the room clears chat and the draft");
        pass("team chat collapse, plus and Enter reopening, and history and draft retention");
    }

    private static void chatTracking(Path artifacts) {
        Harness chatting = harness("P1");
        Harness reference = harness("P1");
        for (Harness h : List.of(chatting, reference)) {
            h.screen.showLobby(lobby(LobbySnapshot.Phase.PLAYING));
            h.screen.enableChat(text -> true);
            h.screen.showGame(chatTrackingFrame(10, 110, 130, 640, 230));
            JComponent root = h.screen.component();
            root.setSize(root.getPreferredSize());
            layout(root);
        }
        chatting.screen.showChat("P1", "오른쪽으로 가요");
        chatting.screen.showChat("P2", "왼쪽으로 가요");
        JComponent arena = (JComponent) find(chatting.screen.component(), "gameArena");
        JComponent plainArena = (JComponent) find(reference.screen.component(), "gameArena");
        BufferedImage before = renderComponent(arena);
        BufferedImage plainBefore = renderComponent(plainArena);
        for (Harness h : List.of(chatting, reference)) {
            h.screen.showGame(chatTrackingFrame(11, 170, 160, 580, 200));
            h.time.set(25_000_000L);
        }
        BufferedImage middle = renderComponent(arena);
        BufferedImage plainMiddle = renderComponent(plainArena);
        save(chatting.screen, artifacts.resolve("chat-moving.png"));
        chatting.time.set(50_000_000L);
        reference.time.set(50_000_000L);
        BufferedImage after = renderComponent(arena);
        BufferedImage plainAfter = renderComponent(plainArena);
        for (boolean local : new boolean[] {true, false}) {
            Point from = bubbleCenter(before, plainBefore, local);
            Point halfway = bubbleCenter(middle, plainMiddle, local);
            Point to = bubbleCenter(after, plainAfter, local);
            int direction = local ? 1 : -1;
            check(direction * (to.x - from.x) > 20 && direction * (to.y - from.y) > 10,
                    "The bubble moves with its sender on both axes");
            check(Math.abs(2 * halfway.x - from.x - to.x) <= 2 && Math.abs(2 * halfway.y - from.y - to.y) <= 2,
                    "The bubble follows the sender at the interpolated position between snapshots");
        }
        pass("local and remote speech bubbles follow moving players between server snapshots");
    }

    private static VerifiedSnapshot chatTrackingFrame(int tick, int firstX, int firstY, int secondX, int secondY) {
        GameSnapshot game = new GameSnapshot(tick, GameSnapshot.Phase.RUNNING, 1,
                List.of(new GameSnapshot.Player("P1", firstX, firstY, 100, 100),
                        new GameSnapshot.Player("P2", secondX, secondY, 100, 100)), List.of(), List.of());
        return new VerifiedSnapshot(1, "R1", match(1), "mvp-1", 3, "0".repeat(64), game);
    }

    private static Point bubbleCenter(BufferedImage withChat, BufferedImage plain, boolean left) {
        int split = withChat.getWidth() / 2;
        int start = left ? 0 : split;
        int end = left ? split : withChat.getWidth();
        int leftmost = end;
        int rightmost = start;
        int highest = withChat.getHeight();
        int lowest = 0;
        for (int y = 0; y < withChat.getHeight(); y++) {
            for (int x = start; x < end; x++) {
                if (withChat.getRGB(x, y) == plain.getRGB(x, y)) { continue; }
                leftmost = Math.min(leftmost, x);
                rightmost = Math.max(rightmost, x);
                highest = Math.min(highest, y);
                lowest = Math.max(lowest, y);
            }
        }
        check(leftmost < rightmost && highest < lowest, "Speech bubble must be visible");
        return new Point((leftmost + rightmost) / 2, (highest + lowest) / 2);
    }

    private static boolean sameUpperArena(BufferedImage first, BufferedImage second) {
        for (int y = 0; y < first.getHeight() / 3; y++) {
            for (int x = 0; x < first.getWidth(); x++) {
                if (first.getRGB(x, y) != second.getRGB(x, y)) { return false; }
            }
        }
        return true;
    }

    private static void save(MvpGameScreen screen, Path path) {
        JComponent root = screen.component(); root.setSize(root.getPreferredSize()); layout(root);
        try { ImageIO.write(renderComponent(root), "png", path.toFile()); }
        catch (java.io.IOException failure) { throw new AssertionError(failure); }
    }

    private static BufferedImage renderComponent(JComponent component) {
        BufferedImage image = new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try { component.printAll(graphics); } finally { graphics.dispose(); }
        return image;
    }

    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) { if (child instanceof Container nested) { layout(nested); } }
    }

    private static Harness active() {
        Harness h = harness("P1");
        h.screen.showLobby(lobby(LobbySnapshot.Phase.PLAYING));
        h.screen.showGame(verified(10, 3, 1, GameSnapshot.Phase.RUNNING, match(1), 100, 80));
        return h;
    }

    private static Harness harness(String id) {
        AtomicLong time = new AtomicLong();
        List<GameInput> sent = new ArrayList<>();
        MvpGameScreen screen = new MvpGameScreen(time::get, false);
        screen.enterRoom(id, input -> { sent.add(input); return true; });
        return new Harness(screen, time, sent);
    }

    private record Harness(MvpGameScreen screen, AtomicLong time, List<GameInput> sent) { }

    private static LobbySnapshot lobby(LobbySnapshot.Phase phase) {
        return new LobbySnapshot("R1", phase, List.of(new LobbySnapshot.Member("P1", true), new LobbySnapshot.Member("P2", false)));
    }

    private static VerifiedSnapshot verified(long tick, long sequence, int stage, GameSnapshot.Phase phase,
            String match, int x, int hp) {
        return new VerifiedSnapshot(1, "R1", match, "mvp-1", sequence, "0".repeat(64), new GameSnapshot(tick, phase, stage,
                List.of(new GameSnapshot.Player("P1", x, 160, hp, 100), new GameSnapshot.Player("P2", 180, 160, 100, 100)),
                phase == GameSnapshot.Phase.RUNNING ? List.of(new GameSnapshot.Monster("M1", "chaser", 500, 200, 40, 40)) : List.of(),
                List.of()));
    }

    private static String match(int number) { return "%032x".formatted(number); }

    private static GameSnapshot.Player player(GameSnapshot game, String id) {
        return game.players().stream().filter(p -> p.playerId().equals(id)).findFirst().orElseThrow();
    }

    private static void key(MvpGameScreen screen, int key, boolean release) {
        JComponent root = screen.component();
        Object name = root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke(key, 0, release));
        check(name != null, "Missing key binding");
        root.getActionMap().get(name).actionPerformed(new ActionEvent(root, ActionEvent.ACTION_PERFORMED, name.toString()));
    }

    private static String label(Container root, String name) { return ((JLabel) find(root, name)).getText(); }

    private static Component find(Container root, String name) {
        if (name.equals(root.getName())) { return root; }
        for (Component child : root.getComponents()) {
            if (name.equals(child.getName())) { return child; }
            if (child instanceof Container nested) {
                Component result = find(nested, name);
                if (result != null) { return result; }
            }
        }
        return null;
    }

    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }

    private static void expect(Class<? extends Throwable> expected, Runnable action) {
        try { action.run(); }
        catch (Throwable failure) {
            if (expected.isInstance(failure)) { return; }
            throw new AssertionError("Unexpected exception", failure);
        }
        throw new AssertionError("Expected " + expected.getSimpleName());
    }

    private static void pass(String message) { System.out.println("PASS " + message); }

    private static final class FocusManager extends DefaultKeyboardFocusManager {
        void focus(Component component) { setGlobalFocusOwner(component); }
    }
}
