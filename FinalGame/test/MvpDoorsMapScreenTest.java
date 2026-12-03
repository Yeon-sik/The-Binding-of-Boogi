import java.awt.Component;
import java.awt.Container;
import java.awt.DefaultKeyboardFocusManager;
import java.awt.Graphics2D;
import java.awt.KeyboardFocusManager;
import java.awt.event.ActionEvent;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/** 문 PNG·배치 기준점·열림, 실제 지도 연결과 Tab 입력을 함께 검사한다. */
public final class MvpDoorsMapScreenTest {
    private MvpDoorsMapScreenTest() { }
    private static final int MARGIN = MvpDoorArt.VIEW_MARGIN;

    public static void main(String[] args) throws Exception {
        Path output = Files.createTempDirectory(Files.createDirectories(Path.of("build/doors-map")), "screens-");
        SwingUtilities.invokeAndWait(() -> {
            try {
                var sprites = new MvpSprites();
                nativeAssets(sprites);
                doorOpening(sprites, output);
                mapConnections(sprites, output);
                unknownRooms(sprites);
                keyboard(output);
                teamControls(output);
            } catch (java.io.IOException error) { throw new AssertionError(error); }
        });
        System.out.println("ALL DOOR AND MAP TESTS PASSED: native art, thresholds, unlock motion, topology and map controls");
        System.out.println("DOOR_MAP_ARTIFACTS=" + output.toAbsolutePath());
    }

    private static void nativeAssets(MvpSprites sprites) throws java.io.IOException {
        var art = sprites.doorArt();
        check(art != null && sprites.mapArt() != null, "Door, perimeter and map assets load from source or bundled resources");
        Path assets = Files.isDirectory(Path.of("FinalGame/assets")) ? Path.of("FinalGame/assets") : Path.of("assets");
        var size = MvpRoomGrid.DUNGEON;
        for (var kind : List.of(DungeonLayout.Kind.NORMAL, DungeonLayout.Kind.GOLD, DungeonLayout.Kind.SHOP, DungeonLayout.Kind.BOSS)) {
            String prefix = kind == DungeonLayout.Kind.NORMAL ? "entrance" : kind.name().toLowerCase(java.util.Locale.ROOT);
            for (var direction : MvpDungeonMap.Direction.values()) {
                String facing = switch (direction) { case UP -> "north"; case RIGHT -> "east"; case DOWN -> "south"; case LEFT -> "west"; };
                for (var state : MvpDoorArt.State.values()) {
                    String id = prefix + "-" + facing + "-" + state.name().toLowerCase(java.util.Locale.ROOT);
                    BufferedImage expected = ImageIO.read(assets.resolve("sprites/pixel-grid-v2/room-doors-v1/parts/" + id + ".png").toFile());
                    BufferedImage frame = art.frame(kind, direction, state);
                    var origin = MvpDoorArt.origin(size, direction);
                    for (int y = 0; y < 96; y++) {
                        for (int x = 0; x < 96; x++) {
                            check(frame.getRGB(x, y) == expected.getRGB(x, y), "Native door pixels stay intact");
                            if ((frame.getRGB(x, y) >>> 24) == 0) { continue; }
                            boolean outside = switch (direction) {
                                case UP -> origin.y + y <= 0;
                                case RIGHT -> origin.x + x >= size.width() - 1;
                                case DOWN -> origin.y + y >= size.height() - 1;
                                case LEFT -> origin.x + x <= 0;
                            };
                            check(outside, "Door body stays outside the floor in all directions");
                        }
                    }
                }
            }
        }
        var walls = new BufferedImage(size.width() + 68, size.height() + 68, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = walls.createGraphics();
        try { g.translate(34, 34); art.paintWalls(g, size); } finally { g.dispose(); }
        for (int y = 0; y < size.height(); y++) {
            for (int x = 0; x < size.width(); x++) {
                check((walls.getRGB(x + 34, y + 34) >>> 24) == 0, "Perimeter art does not consume floor cells");
            }
        }
        check((walls.getRGB(34 + size.centerX(), 20) >>> 24) != 0
                && (walls.getRGB(20, 34 + size.centerY()) >>> 24) != 0
                && (walls.getRGB(34 + size.width() + 12, 34 + size.centerY()) >>> 24) != 0
                && (walls.getRGB(34 + size.centerX(), 34 + size.height() + 12) >>> 24) != 0,
                "Stone faces surround all four sides");
    }

    private static void doorOpening(MvpSprites sprites, Path output) throws java.io.IOException {
        var renderer = new MvpArenaRenderer(sprites);
        var locked = room(false, 10);
        renderer.accept(locked, "P1", 0);
        BufferedImage closed = arena(renderer, locked, 0);
        assertDoors(closed, sprites.doorArt(), MvpDungeonView.from(locked), MvpDoorArt.State.CLOSED);
        var open = room(true, 11);
        renderer.accept(open, "P1", 0);
        assertDoors(arena(renderer, open, 0), sprites.doorArt(), MvpDungeonView.from(open), MvpDoorArt.State.CLOSED);
        BufferedImage opening = arena(renderer, open, 180_000_000L);
        assertDoors(opening, sprites.doorArt(), MvpDungeonView.from(open), MvpDoorArt.State.OPENING);
        BufferedImage opened = arena(renderer, open, 290_000_000L);
        assertDoors(opened, sprites.doorArt(), MvpDungeonView.from(open), MvpDoorArt.State.OPEN);
        assertDoors(arena(renderer, open, 2_000_000_000L), sprites.doorArt(), MvpDungeonView.from(open), MvpDoorArt.State.OPEN);
        ImageIO.write(closed, "png", output.resolve("four-doors-closed.png").toFile());
        ImageIO.write(opening, "png", output.resolve("four-doors-opening.png").toFile());
        ImageIO.write(opened, "png", output.resolve("four-doors-open.png").toFile());
    }

    private static BufferedImage arena(MvpArenaRenderer renderer, GameSnapshot game, long now) {
        var size = MvpRoomGrid.DUNGEON;
        var image = new BufferedImage(size.width() + MARGIN * 2, size.height() + MARGIN * 2, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try { g.translate(MARGIN, MARGIN); renderer.paint(g, game, "P1", now, MvpDungeonView.from(game)); }
        finally { g.dispose(); }
        return image;
    }

    private static void assertDoors(BufferedImage scene, MvpDoorArt art, MvpDungeonView map, MvpDoorArt.State state) {
        for (var door : map.doors()) {
            var frame = art.frame(MvpDoorArt.kind(map.currentRoom(), map.room(door.targetRoomId())), door.direction(), state);
            var at = MvpDoorArt.origin(MvpRoomGrid.DUNGEON, door.direction());
            for (int y = 0; y < 96; y++) {
                for (int x = 0; x < 96; x++) {
                    if ((frame.getRGB(x, y) >>> 24) != 255) { continue; }
                    check(scene.getRGB(MARGIN + at.x + x, MARGIN + at.y + y) == frame.getRGB(x, y),
                            "Arena paints the correct room kind, direction and unlock frame");
                }
            }
        }
    }

    private static void mapConnections(MvpSprites sprites, Path output) throws java.io.IOException {
        var layout = new DungeonLayout(List.of(
                new DungeonLayout.Cell("A", DungeonLayout.Kind.NORMAL, 1, 1, -1),
                new DungeonLayout.Cell("B", DungeonLayout.Kind.NORMAL, 2, 1, 0),
                new DungeonLayout.Cell("C", DungeonLayout.Kind.NORMAL, 2, 2, 1),
                new DungeonLayout.Cell("D", DungeonLayout.Kind.NORMAL, 1, 2, 0),
                new DungeonLayout.Cell("BOSS", DungeonLayout.Kind.BOSS, 3, 1, 1)));
        var dungeon = GameSnapshot.Dungeon.beginStage(new GameSnapshot.RoomVisit("A", 1), null, layout);
        var game = new GameSnapshot(0, GameSnapshot.Phase.RUNNING, 1, List.of(), List.of(), List.of(), dungeon);
        var map = MvpDungeonView.from(game);
        BufferedImage first = mapImage(sprites.mapArt(), map, 0);
        BufferedImage next = mapImage(sprites.mapArt(), map, 400_000_000L);
        Path assets = Files.isDirectory(Path.of("FinalGame/assets")) ? Path.of("FinalGame/assets") : Path.of("assets");
        BufferedImage paper = ImageIO.read(assets.resolve("ui/concepts/dungeon-map-v1/parts/paper-compact.png").toFile());
        check(first.getRGB(57, 82) == paper.getRGB(57, 82), "Adjacent C and D rooms without a door have no map link");
        check(first.getRGB(57, 64) != paper.getRGB(57, 64), "The real A to B doorway has a map link");
        int changed = 0;
        for (int y = 0; y < first.getHeight(); y++) {
            for (int x = 0; x < first.getWidth(); x++) {
                if (first.getRGB(x, y) == next.getRGB(x, y)) { continue; }
                check(x >= 37 && x < 57 && y >= 57 && y < 73, "Only the current room highlight animates");
                changed++;
            }
        }
        check(changed > 0 && MvpMapArt.currentFrame(960_000_000L) == 0, "The three-frame current room highlight loops");
        ImageIO.write(first, "png", output.resolve("map-links.png").toFile());
    }

    private static BufferedImage mapImage(MvpMapArt art, MvpDungeonView map, long now) {
        return mapImage(art, map, now, false);
    }

    private static BufferedImage mapImage(MvpMapArt art, MvpDungeonView map, long now, boolean expanded) {
        var image = new BufferedImage(expanded ? MvpMapArt.EXPANDED_WIDTH : MvpMapArt.COMPACT_WIDTH,
                expanded ? MvpMapArt.EXPANDED_HEIGHT : MvpMapArt.COMPACT_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try { art.paint(g, map, 1, now, 0, 0, expanded); } finally { g.dispose(); }
        return image;
    }

    private static void unknownRooms(MvpSprites sprites) {
        var layout = new DungeonLayout(List.of(
                new DungeonLayout.Cell("A", DungeonLayout.Kind.NORMAL, 1, 1, -1),
                new DungeonLayout.Cell("GOLD", DungeonLayout.Kind.GOLD, 2, 1, 0),
                new DungeonLayout.Cell("SHOP", DungeonLayout.Kind.SHOP, 1, 2, 0),
                new DungeonLayout.Cell("BOSS", DungeonLayout.Kind.BOSS, 1, 0, 0)));
        var before = GameSnapshot.Dungeon.beginStage(new GameSnapshot.RoomVisit("A", 1), null, layout);
        var visit = before.clearCurrent().enter(new GameSnapshot.RoomVisit("GOLD", 2));
        var returnToStart = visit.clearCurrent().enter(new GameSnapshot.RoomVisit("A", 3));
        for (boolean expanded : new boolean[] {false, true}) {
            int scale = expanded ? 2 : 1;
            int goldX = (expanded ? 117 : 48) + 28 * scale;
            int y = (expanded ? 79 : 48) + 22 * scale;
            var hidden = drawRoomMarkers(sprites, before, expanded);
            for (int dy = 0; dy < 8 * scale; dy++) {
                for (int dx = 0; dx < 9 * scale; dx++) {
                    int pixel = hidden.getRGB(goldX + dx, y + dy);
                    check(pixel == hidden.getRGB(goldX - 23 * scale + dx, y + 18 * scale + dy)
                            && pixel == hidden.getRGB(goldX - 23 * scale + dx, y - 18 * scale + dy),
                            "All three special rooms use the same unvisited marker");
                }
            }
            int pixelX = goldX + 4 * scale;
            check(hidden.getRGB(pixelX, y) == 0xffb5a090, "An unvisited room draws the question mark");
            check(drawRoomMarkers(sprites, visit, expanded).getRGB(pixelX, y) == 0xffdfb55c,
                    "Entering the room reveals its gold marker");
            check(drawRoomMarkers(sprites, returnToStart, expanded).getRGB(pixelX, y) == 0xffdfb55c,
                    "The revealed marker remains visible after leaving the room");
        }
    }

    private static BufferedImage drawRoomMarkers(MvpSprites sprites, GameSnapshot.Dungeon dungeon, boolean expanded) {
        var game = new GameSnapshot(0, GameSnapshot.Phase.RUNNING, 1, List.of(), List.of(), List.of(), dungeon);
        return mapImage(sprites.mapArt(), MvpDungeonView.from(game), 0, expanded);
    }

    private static void keyboard(Path output) throws java.io.IOException {
        AtomicLong clock = new AtomicLong();
        var sent = new ArrayList<GameInput>();
        var screen = new MvpGameScreen(clock::get, false);
        screen.enterRoom("P1", input -> { sent.add(input); return true; });
        screen.showLobby(new LobbySnapshot("R1", LobbySnapshot.Phase.PLAYING,
                List.of(new LobbySnapshot.Member("P1", true), new LobbySnapshot.Member("P2", true))));
        screen.showGame(envelope(room(true, 11), 4));
        check(screen.mapMode() == MvpGameScreen.MapMode.COMPACT, "A new game starts with the normal minimap");
        save(screen, output.resolve("door-map-ui.png"));
        key(screen, KeyEvent.VK_D, false);
        key(screen, KeyEvent.VK_TAB, false);
        check(screen.mapExpanded() && sent.getLast().equals(new GameInput.Move(0, 0)), "Opening the map stops held movement");
        key(screen, KeyEvent.VK_TAB, false);
        check(screen.mapExpanded(), "Key repeat cannot close the expanded map");
        save(screen, output.resolve("expanded-map-ui.png"));
        sent.clear();
        key(screen, KeyEvent.VK_UP, false); clock.set(200_000_000L); screen.pulse();
        check(sent.isEmpty(), "The local player does not attack while reading the map");
        key(screen, KeyEvent.VK_TAB, true); key(screen, KeyEvent.VK_TAB, false);
        check(screen.mapMode() == MvpGameScreen.MapMode.COMPACT, "Tab closes the expansion and leaves the normal minimap");
        key(screen, KeyEvent.VK_TAB, false);
        check(screen.mapMode() == MvpGameScreen.MapMode.COMPACT, "A repeated Tab cannot immediately expand the map");
        key(screen, KeyEvent.VK_TAB, true);
        tap(screen, KeyEvent.VK_M);
        check(screen.mapMode() == MvpGameScreen.MapMode.HIDDEN, "M hides the normal minimap");
        tap(screen, KeyEvent.VK_TAB);
        check(screen.mapMode() == MvpGameScreen.MapMode.HIDDEN, "Tab leaves a hidden map hidden");
        tap(screen, KeyEvent.VK_M);
        check(screen.mapMode() == MvpGameScreen.MapMode.COMPACT, "M restores the normal minimap");
        tap(screen, KeyEvent.VK_TAB);
        key(screen, KeyEvent.VK_ESCAPE, false);
        check(screen.mapExpanded(), "Escape leaves map size under Tab control");
        key(screen, KeyEvent.VK_M, false); key(screen, KeyEvent.VK_M, false);
        check(screen.mapMode() == MvpGameScreen.MapMode.HIDDEN, "M hides the expanded map once per press");
        key(screen, KeyEvent.VK_M, true);
        screen.showGame(envelope(room(true, 12), 5));
        check(screen.mapMode() == MvpGameScreen.MapMode.HIDDEN, "An ordinary server update preserves hidden mode");
        screen.enableChat(text -> true);
        KeyboardFocusManager previous = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        var focus = new FocusManager();
        KeyboardFocusManager.setCurrentKeyboardFocusManager(focus);
        try {
            focus.focus(findTextInput(screen.component()));
            tap(screen, KeyEvent.VK_TAB);
            tap(screen, KeyEvent.VK_M);
            check(screen.mapMode() == MvpGameScreen.MapMode.HIDDEN, "Typing chat leaves the map hidden");
        } finally { focus.focus(null); KeyboardFocusManager.setCurrentKeyboardFocusManager(previous); }
        tap(screen, KeyEvent.VK_M);
        check(screen.mapMode() == MvpGameScreen.MapMode.COMPACT, "M restores the normal map after hiding the expansion");
        tap(screen, KeyEvent.VK_TAB);
        check(screen.mapExpanded(), "Expanded map is open before focus loss");
        for (var listener : screen.component().getFocusListeners()) {
            listener.focusLost(new FocusEvent(screen.component(), FocusEvent.FOCUS_LOST));
        }
        check(!screen.mapExpanded(), "Focus loss clears the map overlay");
        screen.leaveRoom();
    }

    private static void teamControls(Path output) throws java.io.IOException {
        AtomicLong clock = new AtomicLong();
        var sent = new ArrayList<GameInput>();
        var signals = new ArrayList<TeamSignal.Kind>();
        var screen = new MvpGameScreen(clock::get, false);
        var lobby = new LobbySnapshot("R1", LobbySnapshot.Phase.PLAYING,
                List.of(new LobbySnapshot.Member("P1", true), new LobbySnapshot.Member("P2", true)));
        var game = envelope(room(true, 11), 4);
        screen.enterRoom("P1", sent::add);
        screen.showLobby(lobby);
        screen.showGame(game);
        screen.enableChat(text -> true);
        screen.enableSignals(signals::add);

        key(screen, KeyEvent.VK_ENTER, false);
        key(screen, KeyEvent.VK_1, false);
        key(screen, KeyEvent.VK_D, false);
        tap(screen, KeyEvent.VK_M);
        check(signals.isEmpty() && sent.isEmpty() && screen.mapMode() == MvpGameScreen.MapMode.COMPACT,
                "An open chat blocks inputs before the field gains focus");
        key(screen, KeyEvent.VK_ESCAPE, false);
        key(screen, KeyEvent.VK_TAB, false); key(screen, KeyEvent.VK_TAB, true);
        key(screen, KeyEvent.VK_1, false);
        check(screen.mapExpanded() && signals.isEmpty(), "An expanded map blocks signal hotkeys");

        screen.showConnectionNotice("연결이 끊겼습니다 · 다시 연결하는 중 (45초)");
        key(screen, KeyEvent.VK_TAB, false); key(screen, KeyEvent.VK_TAB, true);
        tap(screen, KeyEvent.VK_M);
        key(screen, KeyEvent.VK_D, false);
        key(screen, KeyEvent.VK_1, false);
        check(screen.mapMode() == MvpGameScreen.MapMode.COMPACT && signals.isEmpty() && sent.isEmpty(),
                "Reconnection closes the map and blocks input");
        save(screen, output.resolve("reconnect-hud.png"));
        screen.showConnectionNotice(null);
        key(screen, KeyEvent.VK_1, false);
        check(signals.equals(List.of(TeamSignal.Kind.GATHER)), "Signal hotkeys resume on reconnection");

        screen.spectateRoom("S1");
        screen.showLobby(lobby);
        screen.showGame(game);
        tap(screen, KeyEvent.VK_TAB);
        check(screen.mapExpanded(), "Spectators can expand the map");
        tap(screen, KeyEvent.VK_M);
        check(screen.mapMode() == MvpGameScreen.MapMode.HIDDEN, "Spectators can hide the map");
        tap(screen, KeyEvent.VK_M);
        check(screen.mapMode() == MvpGameScreen.MapMode.COMPACT, "Spectators can restore the normal minimap");
        key(screen, KeyEvent.VK_D, false);
        key(screen, KeyEvent.VK_2, false);
        check(sent.isEmpty() && signals.size() == 1, "Spectators cannot use previous room input or signal handlers");
        screen.leaveRoom();
    }

    private static GameSnapshot room(boolean cleared, long tick) {
        var layout = new DungeonLayout(List.of(
                new DungeonLayout.Cell("FIGHT_1", DungeonLayout.Kind.NORMAL, 2, 2, -1, "STONE_COURT"),
                new DungeonLayout.Cell("FIGHT_2", DungeonLayout.Kind.NORMAL, 1, 2, 0),
                new DungeonLayout.Cell("GOLD", DungeonLayout.Kind.GOLD, 3, 2, 0),
                new DungeonLayout.Cell("SHOP", DungeonLayout.Kind.SHOP, 2, 3, 0),
                new DungeonLayout.Cell("BOSS", DungeonLayout.Kind.BOSS, 2, 1, 0)));
        var dungeon = GameSnapshot.Dungeon.beginStage(new GameSnapshot.RoomVisit("FIGHT_1", 1), null, layout);
        if (cleared) { dungeon = dungeon.clearCurrent(); }
        return new GameSnapshot(tick, GameSnapshot.Phase.RUNNING, 1,
                List.of(new GameSnapshot.Player("P1", 330, 210, 100, 100), new GameSnapshot.Player("P2", 430, 210, 100, 100)),
                cleared ? List.of() : List.of(new GameSnapshot.Monster("M1", MvpNyangAttack.KIND_ID, 525, 231, 40, 40)),
                List.of(), dungeon);
    }

    private static VerifiedSnapshot envelope(GameSnapshot game, long sequence) {
        return new VerifiedSnapshot(1, "R1", "3".repeat(32), MvpGameModule.RANDOM_PLAN.rulesVersion(), sequence, "0".repeat(64), game);
    }

    private static void tap(MvpGameScreen screen, int code) {
        key(screen, code, false);
        key(screen, code, true);
    }

    private static void key(MvpGameScreen screen, int key, boolean release) {
        var root = screen.component();
        Object action = root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke(key, 0, release));
        check(action != null, "The expected game key is bound");
        root.getActionMap().get(action).actionPerformed(new ActionEvent(root, ActionEvent.ACTION_PERFORMED, action.toString()));
    }

    private static void save(MvpGameScreen screen, Path file) throws java.io.IOException {
        var root = screen.component(); root.setSize(1040, 826); layout(root);
        var image = new BufferedImage(1040, 826, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try { root.printAll(g); } finally { g.dispose(); }
        ImageIO.write(image, "png", file.toFile());
    }

    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) { if (child instanceof Container nested) { layout(nested); } }
    }

    private static JTextField findTextInput(Container container) {
        for (Component child : container.getComponents()) {
            if (child instanceof JTextField field) { return field; }
            if (child instanceof Container nested) { JTextField found = findTextInput(nested); if (found != null) { return found; } }
        }
        return null;
    }

    private static final class FocusManager extends DefaultKeyboardFocusManager {
        void focus(Component component) { setGlobalFocusOwner(component); }
    }

    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
