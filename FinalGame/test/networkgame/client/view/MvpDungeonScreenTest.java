package networkgame.client.view;

import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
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

import networkgame.game.api.DungeonLayout;
import networkgame.game.api.GameInput;
import networkgame.game.api.GameSnapshot;
import networkgame.game.coop.MvpDungeonMap;
import networkgame.game.coop.MvpDungeonView;
import networkgame.protocol.LobbySnapshot;
import networkgame.protocol.VerifiedSnapshot;

// 방 경계를 넘고 던전을 탐험할 때 입력, 현재 방 표시, 미니맵이 서로 맞는지 확인한다.
/** 실제 고정 맵 연습 경로의 문·미니맵·방 경계 입력·전체 진행을 검사한다. */
public final class MvpDungeonScreenTest {
    private static final int[] KEYS = {KeyEvent.VK_W, KeyEvent.VK_A, KeyEvent.VK_S, KeyEvent.VK_D,
            KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT};
    private MvpDungeonScreenTest() { }

    public static void main(String[] args) throws Exception {
        Path artifacts = Files.createTempDirectory(Files.createDirectories(Path.of("build/mvp-dungeon-screen")), "screens-");
        SwingUtilities.invokeAndWait(() -> {
            roomBoundary();
            explore(artifacts);
        });
        System.out.println("ALL MVP DUNGEON SCREEN TESTS PASSED: 2 groups (headless local exploration)");
        System.out.println("DUNGEON_SCREEN_ARTIFACTS=" + artifacts.toAbsolutePath());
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
        check(label(screen.component(), "dungeonLabel").contains("일반방 2"), "Current room label follows the dungeon snapshot");
        screen.showDungeon(envelope(12, 500), metadata(12, "FIGHT_1", 1));
        check(label(screen.component(), "dungeonLabel").contains("일반방 2"), "Older visit cannot overwrite the room on a newer game tick");
        try {
            screen.showDungeon(envelope(12, 48), metadata(13, "FIGHT_2", 2));
            throw new AssertionError("Mismatched dungeon tick was accepted");
        } catch (IllegalArgumentException expected) { /* 서로 다른 시점의 사본을 섞지 않는다. */ }
        screen.leaveRoom();
        check(label(screen.component(), "dungeonLabel").isEmpty(), "Leaving clears room and minimap data");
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
                && label(screen.component(), "dungeonLabel").contains("정리 완료"), "Normal room clears without a stage transition");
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
                && local.snapshot().monsters().getFirst().kindId().equals("chaser"), "Boss room displays the normal placeholder enemy");
        save(screen, artifacts.resolve("boss.png"));
        fight(screen, local, clock);
        check(local.snapshot().phase() == GameSnapshot.Phase.TRANSITION, "Only the boss starts the stage transition");
        check(screen.resultAnimationMillisRemaining() == 770, "The stage-one clear snapshot starts the boss defeat animation");
        for (int i = 0; i < 40; i++) { clock.addAndGet(50_000_000L); screen.pulse(); local.step(); }
        check(local.snapshot().stageId() == 2 && local.dungeon().currentRoomId().equals("FIGHT_1"), "Stage two starts on the same fixed map");
        check(screen.resultAnimationMillisRemaining() == 0, "Stage two discards the previous boss animation");
        save(screen, artifacts.resolve("stage2.png"));
        fight(screen, local, clock);
        travel(screen, local, clock, MvpDungeonMap.Direction.RIGHT);
        fight(screen, local, clock);
        travel(screen, local, clock, MvpDungeonMap.Direction.RIGHT);
        fight(screen, local, clock);
        check(local.snapshot().phase() == GameSnapshot.Phase.CLEARED && label(screen.component(), "phaseLabel").equals("클리어"),
                "Keyboard -> local game -> both stages -> final screen");
        check(screen.resultAnimationMillisRemaining() == 770, "The final clear snapshot starts the boss defeat animation");
        clock.addAndGet(770_000_000L);
        check(screen.resultAnimationMillisRemaining() == 0, "The result becomes available when the animation ends");
        save(screen, artifacts.resolve("cleared.png"));
        local.restart();
        check(local.dungeon().roomVisit() == 1 && local.dungeon().rooms().stream().filter(MvpDungeonView.Room::visited).count() == 1,
                "Restart discards the old visited and cleared map");
        screen.leaveRoom();
        System.out.println("PASS actual local keyboard exploration, branch revisit, placeholder bosses and two-stage completion");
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

    private static void save(MvpGameScreen screen, Path file) {
        JComponent root = screen.component(); root.setSize(960, 680); layout(root);
        BufferedImage image = new BufferedImage(960, 680, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try { root.printAll(g); } finally { g.dispose(); }
        try { ImageIO.write(image, "png", file.toFile()); }
        catch (java.io.IOException error) { throw new AssertionError(error); }
    }

    private static void layout(Container parent) {
        parent.doLayout(); for (Component child : parent.getComponents()) { if (child instanceof Container nested) { layout(nested); } }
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
