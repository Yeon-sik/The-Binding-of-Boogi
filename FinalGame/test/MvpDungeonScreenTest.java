import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/** 실제 고정 맵 연습 경로의 문·미니맵·방 경계 입력·전체 진행을 검사한다. */
public final class MvpDungeonScreenTest {
    private static final int[] KEYS = {KeyEvent.VK_W, KeyEvent.VK_A, KeyEvent.VK_S, KeyEvent.VK_D,
            KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT};
    private MvpDungeonScreenTest() { }

    public static void main(String[] args) throws Exception {
        Path artifacts = Files.createTempDirectory(Files.createDirectories(Path.of("build/mvp-dungeon-screen")), "screens-");
        SwingUtilities.invokeAndWait(() -> {
            roomBoundary();
            floorSnapshotGaps();
            explore(artifacts);
            authoredRoom(artifacts);
            potionShop(artifacts);
        });
        System.out.println("ALL MVP DUNGEON SCREEN TESTS PASSED: room boundaries, local exploration, room practice and shop controls");
        System.out.println("DUNGEON_SCREEN_ARTIFACTS=" + artifacts.toAbsolutePath());
    }

    private static void potionShop(Path artifacts) {
        var screen = new MvpGameScreen(() -> 100_000_000L, false);
        List<GameInput> inputs = new ArrayList<>();
        screen.enterRoom("P1", input -> { inputs.add(input); return true; });
        screen.showLobby(new LobbySnapshot("R1", LobbySnapshot.Phase.PLAYING, List.of(new LobbySnapshot.Member("P1", true))));
        var dungeon = new GameSnapshot.Dungeon(new GameSnapshot.RoomVisit("SHOP", 2), java.util.Set.of("START", "SHOP"),
                java.util.Set.of("START", "SHOP"), MvpDungeonMap.generate(1, 1L));
        var envelope = envelope(1, 100);
        for (int tick = 1; tick <= 4; tick++) {
            int count = tick == 4 ? GameSnapshot.Player.NO_INVENTORY : tick == 1 ? 0 : 1;
            int hp = tick == 3 ? 70 : 100;
            var player = new GameSnapshot.Player("P1", 110, 130, hp, 100, tick == 1 ? 10 : 0, count);
            var game = new GameSnapshot(tick, GameSnapshot.Phase.RUNNING, 1, List.of(player), List.of(), List.of(), dungeon);
            screen.showGame(new VerifiedSnapshot(1, "R1", envelope.matchId(), envelope.rulesVersion(), 3, envelope.headHash(), game));
            if (tick == 1) {
                screen.showMatchGold(10);
                key(screen, KeyEvent.VK_E, false); key(screen, KeyEvent.VK_E, false); key(screen, KeyEvent.VK_E, true);
                check(inputs.equals(List.of(new GameInput.BuyPotion())), "holding E buys once even at full health");
                save(screen, artifacts.resolve("shop-potion.png"));
            } else if (tick == 4) {
                key(screen, KeyEvent.VK_E, false); key(screen, KeyEvent.VK_E, true);
                check(inputs.getLast() instanceof GameInput.BuyHeal, "old server retains instant healing");
            } else {
                key(screen, KeyEvent.VK_Q, false); key(screen, KeyEvent.VK_Q, false); key(screen, KeyEvent.VK_Q, true);
                check(inputs.size() == (tick == 2 ? 1 : 2), "full HP avoids waste and one Q press consumes one dose");
                if (tick == 3) { check(inputs.getLast() instanceof GameInput.UsePotion, "uses the potion"); }
            }
        }
        screen.leaveRoom();
    }

    private static void authoredRoom(Path artifacts) {
        MvpGameScreen screen = new MvpGameScreen(() -> 0, false);
        var session = new MvpLocalPreview.Session(screen, MvpRoomTemplate.STONE_COURT);
        session.restart();
        check(session.dungeon().currentRoomId().equals("FIGHT_1")
                && session.dungeon().currentRoom().template() == MvpRoomTemplate.STONE_COURT,
                "Room practice enters the authored template using the real dungeon module");
        var spawn = MvpRoomTemplate.STONE_COURT.monsterSpawns().getFirst();
        GameSnapshot.Monster monster = session.snapshot().monsters().getFirst();
        check(monster.x() == spawn.centerX() && monster.y() == spawn.centerY(), "Spawn matches the M cell in the blueprint");
        authoredFloor(artifacts);
        save(screen, artifacts.resolve("stone-court.png"));
        session.select("P2");
        session.restart();
        check(session.dungeon().currentRoom().template() == MvpRoomTemplate.STONE_COURT,
                "Changing player and restarting retains the selected room");
        screen.leaveRoom();
        System.out.println("PASS authored stone room practice uses real entry, monster spawning and rendered art");
    }

    private static void authoredFloor(Path artifacts) {
        try {
            Path assets = Path.of(System.getProperty("mvp.assets",
                    Files.isDirectory(Path.of("FinalGame/assets")) ? "FinalGame/assets" : "assets"));
            BufferedImage sheet = ImageIO.read(assets.resolve("sprites/pixel-grid-v2/dungeon-room-v1/room-tiles.png").toFile());
            MvpRoomArt art = MvpRoomArt.fromSheet(sheet);
            check(art != null, "Room tile atlas loads");
            var room = MvpRoomGrid.DUNGEON;
            BufferedImage terrain = new BufferedImage(room.width(), room.height() + 24, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = terrain.createGraphics();
            try {
                g.translate(0, 24);
                art.paintBackground(g, MvpRoomTemplate.STONE_COURT);
                art.paintBackground(g, MvpRoomTemplate.OPEN);
                art.paintBackground(g, MvpRoomTemplate.STONE_COURT);
                int tile = MvpRoomGrid.TILE_SIZE;
                for (int y = 0; y < tile; y++) {
                    for (int x = 0; x < tile; x++) {
                        check(terrain.getRGB(9 * tile + x, 4 * tile + y + 24) == sheet.getRGB(2 * tile + x, y),
                                "Authored floor selects the native tile after switching rooms");
                    }
                }
                art.paintBlocks(g, MvpRoomTemplate.STONE_COURT.blocks());
            } finally { g.dispose(); }
            ImageIO.write(terrain, "png", artifacts.resolve("stone-court-terrain.png").toFile());
        } catch (java.io.IOException error) { throw new AssertionError(error); }
    }

    private static void roomBoundary() {
        AtomicLong clock = new AtomicLong();
        List<GameInput> sent = new ArrayList<>();
        MvpGameScreen screen = new MvpGameScreen(clock::get, false);
        screen.enterRoom("P1", input -> { sent.add(input); return true; });
        screen.showLobby(new LobbySnapshot("R1", LobbySnapshot.Phase.PLAYING,
                List.of(new LobbySnapshot.Member("P1", true), new LobbySnapshot.Member("P2", true))));
        screen.showDungeon(envelope(10, 100), metadata(10, "FIGHT_1", 1));
        key(screen, KeyEvent.VK_D, false);
        key(screen, KeyEvent.VK_RIGHT, false);
        screen.showDungeon(envelope(11, 48), metadata(11, "FIGHT_2", 2));
        sent.clear(); clock.set(100_000_000L); screen.pulse();
        check(sent.isEmpty() && screen.displayedGame().players().getFirst().x() == 48,
                "Room visit change clears keys and snaps interpolation even within the same stage");
        check(roomCaption(screen.component()).contains("일반방 2"), "Current room label follows the dungeon snapshot");
        screen.showDungeon(envelope(12, 500), metadata(12, "FIGHT_1", 1));
        check(roomCaption(screen.component()).contains("일반방 2"), "Older visit cannot overwrite the room on a newer game tick");
        try {
            screen.showDungeon(envelope(12, 48), metadata(13, "FIGHT_2", 2));
            throw new AssertionError("Mismatched dungeon tick was accepted");
        } catch (IllegalArgumentException expected) { /* 서로 다른 시점의 사본을 섞지 않는다. */ }
        screen.leaveRoom();
        check(roomCaption(screen.component()).isEmpty(), "Leaving clears room and minimap data");
        System.out.println("PASS room context, key/interpolation reset and stale metadata guards");
    }

    private static void explore(Path artifacts) {
        AtomicLong clock = new AtomicLong();
        MvpGameScreen screen = new MvpGameScreen(clock::get, false);
        MvpLocalPreview.Session local = new MvpLocalPreview.Session(screen, true);
        local.restart();
        save(screen, artifacts.resolve("locked.png"));
        fight(screen, local, clock);
        check(local.snapshot().phase() == GameSnapshot.Phase.RUNNING
                && roomCaption(screen.component()).contains("정리 완료"), "Normal room clears without a stage transition");
        save(screen, artifacts.resolve("open.png"));
        travel(screen, local, clock, MvpDungeonMap.Direction.RIGHT);
        save(screen, artifacts.resolve("room2.png"));
        GameSnapshot entry = local.snapshot();
        clock.addAndGet(50_000_000L); screen.pulse(); local.step();
        check(local.snapshot().players().equals(entry.players()) && local.snapshot().bullets().isEmpty(), "Old held input does not move players after the doorway");
        fight(screen, local, clock);
        travel(screen, local, clock, MvpDungeonMap.Direction.DOWN);
        fight(screen, local, clock);
        travel(screen, local, clock, MvpDungeonMap.Direction.UP);
        check(local.snapshot().monsters().isEmpty(), "Returning to a cleared room stays peaceful");
        travel(screen, local, clock, MvpDungeonMap.Direction.RIGHT);
        check(local.dungeon().currentRoom().kind() == DungeonLayout.Kind.BOSS
                && local.snapshot().monsters().getFirst().kindId().equals(MvpVscodeBossAttack.KIND_ID), "Boss room displays the VS Code boss");
        save(screen, artifacts.resolve("boss.png"));
        fight(screen, local, clock);
        check(local.snapshot().phase() == GameSnapshot.Phase.RUNNING, "The defeated boss leaves the stage playable");
        check(screen.resultAnimationMillisRemaining() == 770, "Boss defeat animates without ending the stage");
        clock.addAndGet(770_000_000L);
        screen.pulse(); local.step();
        save(screen, artifacts.resolve("boss-exit-open.png"));
        check(label(screen.component(), "controls").contains("계단 근처에서 E")
                && MvpStageExit.label(1).equals("[E] 다음 스테이지"), "The open stairs show their key and action");
        travel(screen, local, clock, MvpDungeonMap.Direction.LEFT);
        travel(screen, local, clock, MvpDungeonMap.Direction.RIGHT);
        check(local.snapshot().monsters().isEmpty() && local.snapshot().phase() == GameSnapshot.Phase.RUNNING,
                "The player can leave and return to the empty boss room");
        screen.enableChat(text -> true);
        screen.showChat("P2", "다음 층으로");
        useExit(screen, local, clock);
        check(local.snapshot().phase() == GameSnapshot.Phase.TRANSITION, "Pressing E near the stairs starts the transition");
        BufferedImage door = save(screen, artifacts.resolve("descent-00.png"));
        for (int i = 1; i < MvpGameRules.TRANSITION_TICKS; i++) {
            clock.addAndGet(50_000_000L); screen.pulse(); local.step();
            if (i == 7) { save(screen, artifacts.resolve("descent-07.png")); }
            if (i == 24) {
                BufferedImage stairs = save(screen, artifacts.resolve("descent-24.png"));
                check(different(door, stairs, 350, 190, 450, 280) > 80000, "Stairwell replaces the play area");
                check(different(door, stairs, 29, 23, 170, 96) > 5_000
                        && different(door, stairs, 795, 27, 120, 20) > 1_000
                        && different(door, stairs, 29, 490, 270, 92) > 8_000,
                        "The stairwell covers the player HUD, minimap, and team chat");
                screen.showMatchGold(99);
                key(screen, KeyEvent.VK_ENTER, false);
                BufferedImage chatOpen = save(screen, artifacts.resolve("descent-chat-open.png"));
                check(different(stairs, chatOpen, 0, 0, 960, 680) == 0, "HUD and chat updates stay behind the transition");
                key(screen, KeyEvent.VK_ESCAPE, false);
                clock.addAndGet(1_100_000_000L); screen.pulse();
                BufferedImage delayed = save(screen, artifacts.resolve("descent-late.png"));
                check(different(stairs, delayed, 350, 260, 450, 220) > 6000, "Steps keep moving while the next snapshot is late");
            }
        }
        clock.addAndGet(50_000_000L); screen.pulse();
        BufferedImage beforeArrival = save(screen, artifacts.resolve("descent-before-arrival.png"));
        local.step();
        check(local.snapshot().stageId() == 2 && local.dungeon().currentRoomId().equals("FIGHT_1"), "Stage two starts on the same fixed map");
        check(screen.resultAnimationMillisRemaining() == 0, "Stage two discards the previous boss animation");
        BufferedImage arrival = save(screen, artifacts.resolve("descent-arrival.png"));
        check(different(beforeArrival, arrival, 0, 0, 960, 680) == 0,
                "The first snapshot and HUD of the new floor remain completely covered");
        key(screen, KeyEvent.VK_TAB, false); key(screen, KeyEvent.VK_TAB, true);
        check(screen.mapExpanded(), "The expansion action opens the map on the new floor");
        BufferedImage expanded = save(screen, artifacts.resolve("descent-expanded-map.png"));
        check(different(arrival, expanded, 0, 0, 960, 680) == 0, "The expanded map stays behind the transition");
        key(screen, KeyEvent.VK_TAB, false); key(screen, KeyEvent.VK_TAB, true);
        clock.addAndGet(200_000_000L); screen.pulse();
        save(screen, artifacts.resolve("descent-reveal.png"));
        clock.addAndGet(MvpStageDescent.OPEN_NANOS); screen.pulse();
        BufferedImage stageTwo = save(screen, artifacts.resolve("stage2.png"));
        check(label(screen.component(), "stageLabel").equals("STAGE 2")
                && different(arrival, stageTwo, 29, 23, 170, 96) > 5_000
                && different(arrival, stageTwo, 795, 27, 120, 20) > 1_000
                && different(arrival, stageTwo, 29, 490, 270, 92) > 8_000,
                "The new stage HUD, minimap, and team chat return as the transition opens");
        fight(screen, local, clock);
        travel(screen, local, clock, MvpDungeonMap.Direction.RIGHT);
        fight(screen, local, clock);
        travel(screen, local, clock, MvpDungeonMap.Direction.RIGHT);
        fight(screen, local, clock);
        check(local.snapshot().phase() == GameSnapshot.Phase.RUNNING && screen.resultAnimationMillisRemaining() == 880,
                "The last boss also leaves an optional exit after its defeat");
        clock.addAndGet(880_000_000L);
        screen.pulse(); local.step();
        save(screen, artifacts.resolve("boss-final-exit.png"));
        check(MvpStageExit.label(2).equals("[E] 탐험 완료"), "The final stairs show the ending action");
        useExit(screen, local, clock);
        check(local.snapshot().phase() == GameSnapshot.Phase.CLEARED && label(screen.component(), "phaseLabel").equals("클리어"),
                "Keyboard -> local game -> both stages -> final screen");
        check(screen.resultAnimationMillisRemaining() == MvpEndingScene.DURATION_MS,
                "The final exit starts the ending after the completed boss defeat");
        BufferedImage cleared = save(screen, artifacts.resolve("cleared.png"));
        var endingHud = hudPart(screen, "localPlayerHud");
        clock.addAndGet(2_190_000_000L);
        screen.pulse();
        save(screen, artifacts.resolve("ending-campus.png"));
        clock.addAndGet(3_010_000_000L);
        screen.pulse();
        var title = save(screen, artifacts.resolve("ending-title.png"));
        check(different(cleared, title, 350, 190, 340, 260) > 40_000, "The campus replaces the final room");
        check(different(endingHud, hudPart(screen, "localPlayerHud"), 0, 0, endingHud.getWidth(), endingHud.getHeight()) == 0
                && different(cleared, title, 795, 27, 120, 20) == 0, "The player HUD and minimap survive the ending");
        local.restart();
        check(local.dungeon().roomVisit() == 1 && local.dungeon().rooms().stream().filter(MvpDungeonView.Room::visited).count() == 1,
                "Restart discards the old visited and cleared map");
        screen.leaveRoom();
        System.out.println("PASS actual local keyboard exploration, branch revisit, VS Code and Claude bosses, and two-stage completion");
    }

    private static void floorSnapshotGaps() {
        var descent = new MvpStageDescent();
        var first = new GameSnapshot(1, GameSnapshot.Phase.RUNNING, 1, List.of(), List.of(), List.of());
        var second = new GameSnapshot(42, GameSnapshot.Phase.RUNNING, 2, List.of(), List.of(), List.of());
        var aborted = new GameSnapshot(43, GameSnapshot.Phase.ABORTED, 2, List.of(), List.of(), List.of());
        descent.accept(null, first, "P1", 0);
        check(!drawsDescent(descent, 0), "An initial snapshot opens directly on the room");
        descent.accept(first, second, "P1", 1000);
        check(drawsDescent(descent, 1000), "A missed TRANSITION snapshot still reveals the new floor");
        check(!drawsDescent(descent, 1000 + MvpStageDescent.OPEN_NANOS), "The reveal finishes on its own clock");
        descent.accept(first, second, "P1", 2000);
        descent.accept(second, aborted, "P1", 2001);
        check(!drawsDescent(descent, 2001), "Disconnect immediately releases the play area for the result");
    }

    private static boolean drawsDescent(MvpStageDescent descent, long now) {
        BufferedImage image = new BufferedImage(240, 144, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try { descent.paint(g, 240, 144, new AffineTransform(), g.getFont(), now); } finally { g.dispose(); }
        return (image.getRGB(0, 0) >>> 24) != 0;
    }

    private static void useExit(MvpGameScreen screen, MvpLocalPreview.Session local, AtomicLong clock) {
        var size = MvpRoomGrid.sizeOf(local.snapshot());
        for (int tick = 0; tick < 100 && local.snapshot().phase() == GameSnapshot.Phase.RUNNING; tick++) {
            var player = local.snapshot().players().getFirst();
            int dx = MvpStageExit.centerX(size) - player.x() - 14;
            int dy = MvpStageExit.centerY(size) - player.y() - 14;
            if (Math.abs(dx) <= 6 && Math.abs(dy) <= 6) { break; }
            keys(screen, Math.abs(dx) > 6 ? Integer.signum(dx) : 0, Math.abs(dy) > 6 ? Integer.signum(dy) : 0, 0);
            clock.addAndGet(50_000_000L); screen.pulse(); local.step();
        }
        keys(screen, 0, 0, 0);
        var player = local.snapshot().players().getFirst();
        check(local.snapshot().phase() == GameSnapshot.Phase.RUNNING && MvpStageExit.inRange(size, player.x(), player.y()),
                "The keyboard can move onto the stairs without activating them");
        key(screen, KeyEvent.VK_E, false);
        key(screen, KeyEvent.VK_E, true);
        clock.addAndGet(50_000_000L); screen.pulse(); local.step();
    }

    private static void fight(MvpGameScreen screen, MvpLocalPreview.Session local, AtomicLong clock) {
        for (int i = 0; i < 300 && !local.snapshot().monsters().isEmpty() && local.snapshot().phase() == GameSnapshot.Phase.RUNNING; i++) {
            GameSnapshot.Player p = local.snapshot().players().getFirst();
            GameSnapshot.Monster m = local.snapshot().monsters().getFirst();
            int dx = m.x() - p.x() - 14;
            int dy = m.y() - p.y() - 14;
            boolean horizontal = Math.abs(dx) >= Math.abs(dy);
            int mx = !horizontal && Math.abs(dx) > 8 ? Integer.signum(dx) : 0;
            int my = horizontal && Math.abs(dy) > 8 ? Integer.signum(dy) : 0;
            int attack = horizontal ? (dx >= 0 ? KeyEvent.VK_RIGHT : KeyEvent.VK_LEFT) : (dy >= 0 ? KeyEvent.VK_DOWN : KeyEvent.VK_UP);
            keys(screen, mx, my, attack);
            clock.addAndGet(50_000_000L); screen.pulse(); local.step();
        }
        check(local.snapshot().monsters().isEmpty(), "Actual screen input can clear the room");
        keys(screen, 0, 0, 0);
    }

    private static void travel(MvpGameScreen screen, MvpLocalPreview.Session local, AtomicLong clock, MvpDungeonMap.Direction direction) {
        long visit = local.dungeon().roomVisit();
        for (int i = 0; i < 100 && local.dungeon().roomVisit() == visit; i++) {
            GameSnapshot.Player p = local.snapshot().players().getFirst();
            int delta = direction.dx != 0 ? 196 - p.y() : 346 - p.x();
            int dx = Math.abs(delta) > 8 ? (direction.dx == 0 ? Integer.signum(delta) : 0) : direction.dx;
            int dy = Math.abs(delta) > 8 ? (direction.dx != 0 ? Integer.signum(delta) : 0) : direction.dy;
            keys(screen, dx, dy, 0);
            clock.addAndGet(50_000_000L); screen.pulse(); local.step();
        }
        check(local.dungeon().roomVisit() == visit + 1, "Keyboard movement can traverse an open doorway");
    }

    private static void keys(MvpGameScreen screen, int dx, int dy, int attack) {
        for (int key : KEYS) { key(screen, key, true); }
        if (dx != 0) { key(screen, dx > 0 ? KeyEvent.VK_D : KeyEvent.VK_A, false); }
        if (dy != 0) { key(screen, dy > 0 ? KeyEvent.VK_S : KeyEvent.VK_W, false); }
        if (attack != 0) { key(screen, attack, false); }
    }

    private static void key(MvpGameScreen screen, int code, boolean release) {
        JComponent root = screen.component();
        Object name = root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke(code, 0, release));
        root.getActionMap().get(name).actionPerformed(new ActionEvent(root, ActionEvent.ACTION_PERFORMED, name.toString()));
    }

    private static VerifiedSnapshot envelope(long tick, int x) {
        return new VerifiedSnapshot(1, "R1", "0".repeat(31) + "1", "mvp-fixed-rooms-1", 3, "0".repeat(64),
                new GameSnapshot(tick, GameSnapshot.Phase.RUNNING, 1,
                        List.of(new GameSnapshot.Player("P1", x, 172, 100, 100)), List.of(), List.of()));
    }

    private static MvpDungeonView metadata(long tick, String current, long visit) {
        return new MvpDungeonView(tick, 1, current, visit, MvpDungeonMap.ROOMS.stream().map(room -> new MvpDungeonView.Room(
                room.id(), room.label(), room.kind(), room.mapX(), room.mapY(), true, true,
                room.exits(), room.template())).toList(), List.of());
    }

    private static BufferedImage save(MvpGameScreen screen, Path file) {
        JComponent root = screen.component(); root.setSize(960, 680); layout(root);
        BufferedImage image = new BufferedImage(960, 680, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try { root.printAll(g); } finally { g.dispose(); }
        try { ImageIO.write(image, "png", file.toFile()); }
        catch (java.io.IOException error) { throw new AssertionError(error); }
        return image;
    }

    private static BufferedImage hudPart(MvpGameScreen screen, String name) {
        JComponent part = named(screen.component(), name);
        BufferedImage image = new BufferedImage(part.getWidth(), part.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try { part.printAll(g); } finally { g.dispose(); }
        return image;
    }

    private static JComponent named(Container root, String name) {
        for (Component child : root.getComponents()) {
            if (name.equals(child.getName())) { return (JComponent) child; }
            if (child instanceof Container nested) {
                JComponent found = named(nested, name); if (found != null) { return found; }
            }
        }
        return null;
    }

    private static int different(BufferedImage first, BufferedImage second, int x, int y, int width, int height) {
        int changed = 0;
        for (int row = y; row < y + height; row++) {
            for (int col = x; col < x + width; col++) {
                if (first.getRGB(col, row) != second.getRGB(col, row)) { changed++; }
            }
        }
        return changed;
    }

    private static void layout(Container parent) {
        parent.doLayout(); for (Component child : parent.getComponents()) { if (child instanceof Container nested) { layout(nested); } }
    }

    private static String roomCaption(Container root) {
        return named(root, "gameArena").getAccessibleContext().getAccessibleDescription();
    }

    private static String label(Container root, String name) {
        for (Component child : root.getComponents()) {
            if (name.equals(child.getName())) { return ((JLabel) child).getText(); }
            if (child instanceof Container nested) { String result = label(nested, name); if (result != null) { return result; } }
        }
        return null;
    }

    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
