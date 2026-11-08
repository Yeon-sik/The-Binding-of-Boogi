import java.awt.Graphics2D;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/** B 화면에서 최신 합성·종이 탄환·몬스터 이미지를 실제로 사용하는지 검사한다. */
public final class MvpAssetsScreenTest {
    private MvpAssetsScreenTest() { }
    private static long ms(long value) { return value * 1_000_000L; }

    public static void main(String[] args) throws Exception {
        Path artifacts = Files.createTempDirectory(Files.createDirectories(Path.of("build/mvp-assets")), "screens-");
        SwingUtilities.invokeAndWait(() -> {
            try {
                clocks();
                MvpSprites sprites = new MvpSprites();
                compositions(sprites, artifacts);
                paperAndDedupe(sprites);
                monsters(sprites);
                keyboard();
                actualRenderer(sprites, artifacts);
            } catch (java.io.IOException error) { throw new AssertionError(error); }
        });
        System.out.println("ALL MVP ASSET TESTS PASSED: 6 groups, 80 attack/gait combinations and 48 monster frames");
        System.out.println("ASSET_ARTIFACTS=" + artifacts.toAbsolutePath());
    }

    private static void clocks() {
        MvpPlayerAnimation animation = new MvpPlayerAnimation();
        animation.movement(1, 0, 0);
        check(animation.pose(ms(120)).walkFrame() == 1, "Walking starts at its own clock");
        animation.attack(MvpPlayerAnimation.Facing.DOWN, ms(160));
        check(animation.pose(ms(180)).walkFrame() == 1 && animation.pose(ms(180)).attackFrame() == 0,
                "Starting attack does not reset walking");
        animation.attack(MvpPlayerAnimation.Facing.LEFT, ms(200));
        check(animation.pose(ms(260)).walkFrame() == 2 && animation.pose(ms(260)).attackFrame() == 1,
                "Repeated attacks do not rewind gait");
        animation.movement(0, 0, ms(280));
        check(animation.pose(ms(300)).walkFrame() == -1 && animation.pose(ms(300)).attackFrame() == 2,
                "Stopping legs does not cancel the arm animation");
        animation.movement(0, -1, ms(310));
        check(animation.pose(ms(330)).walkFrame() == 0 && animation.pose(ms(330)).attackFrame() == 2,
                "Walking can begin during an attack");
        animation.aim(MvpPlayerAnimation.Facing.RIGHT);
        check(animation.pose(ms(600)).facing() == MvpPlayerAnimation.Facing.RIGHT, "Aim persists between shots");
        animation.aim(null);
        check(animation.pose(ms(610)).facing() == MvpPlayerAnimation.Facing.UP, "Release restores movement facing");
        pass("independent walking and attack clocks, stop/start and held aim");
    }

    private static void compositions(MvpSprites sprites, Path artifacts) throws java.io.IOException {
        BufferedImage contact = new BufferedImage(640, 320, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = contact.createGraphics();
        int count = 0;
        try {
            for (var direction : MvpPlayerAnimation.Facing.values()) {
                for (int walk = -1; walk < 4; walk++) {
                    BufferedImage motion = sprites.player(new MvpPlayerAnimation.Pose(direction, walk, -1));
                    check(motion != null, "B player compositor must load real assets, not silently fall back");
                    for (int attack = 0; attack < 4; attack++) {
                        BufferedImage composed = sprites.player(new MvpPlayerAnimation.Pose(direction, walk, attack));
                        check(composed.getWidth() == 64 && composed.getHeight() == 64, "Native 64px composition");
                        for (int y = 0; y < 37 + (walk < 0 ? 0 : walk % 2); y++) {
                            for (int x = 0; x < 64; x++) {
                                if ((motion.getRGB(x, y) >>> 24) != 0) {
                                    check(composed.getRGB(x, y) == motion.getRGB(x, y), "Attack cannot redraw the shared hood");
                                }
                            }
                        }
                        for (int y = 57; y < 64; y++) {
                            for (int x = 0; x < 64; x++) { check(composed.getRGB(x, y) == motion.getRGB(x, y), "Attack keeps the moving feet"); }
                        }
                        count++;
                    }
                    g.drawImage(sprites.player(new MvpPlayerAnimation.Pose(direction, walk, 1)),
                            (walk + 1) * 128, direction.ordinal() * 80, null);
                }
            }
        } finally { g.dispose(); }
        check(count == 80, "All gait/attack combinations checked");
        ImageIO.write(contact, "png", artifacts.resolve("moving-attacks.png").toFile());
        pass("all eighty composed poses preserve hood and walking feet");
    }

    private static void paperAndDedupe(MvpSprites sprites) {
        for (int phase = 0; phase < 4; phase++) {
            BufferedImage image = sprites.paper(ms(phase * 80L));
            check(image != null && image.getWidth() == 16 && image.getHeight() == 16, "Native 16px paper");
            BufferedImage rotated = sprites.paper(ms((phase + 1L) * 80));
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) { check(image.getRGB(x, y) == rotated.getRGB(15 - y, x), "Exact quarter-turn without resampling"); }
            }
        }
        check(sprites.paper(ms(320)) == sprites.paper(0), "Paper loops every 320ms");
        MvpArenaRenderer renderer = new MvpArenaRenderer(sprites);
        GameSnapshot empty = world(0, List.of());
        GameSnapshot firing = world(1, List.of(new GameSnapshot.Bullet("B1", "P1", 360, 260)));
        renderer.accept(empty, "P1", 0);
        renderer.accept(firing, "P1", ms(10));
        renderer.accept(firing, "P1", ms(80));
        check(renderer.projectile("B1", ms(90)) == sprites.paper(ms(80)), "Repeated snapshots do not rewind paper rotation");
        check(renderer.playerPose(firing.players().getFirst(), "P1", firing.phase(), ms(120)).attackFrame() == 2,
                "Repeated bullet ID cannot restart the attack");
        renderer.accept(world(2, List.of(new GameSnapshot.Bullet("B1", "P1", 360, 260),
                new GameSnapshot.Bullet("B2", "P2", 420, 260))), "P1", ms(90));
        check(renderer.projectile("B2", ms(90)) == sprites.paper(0) && renderer.projectile("B1", ms(90)) == sprites.paper(ms(80)),
                "Each projectile has its own birth time");
        renderer.reset(); renderer.accept(firing, "P1", ms(1000));
        check(renderer.playerPose(firing.players().getFirst(), "P1", firing.phase(), ms(1000)).attackFrame() == -1,
                "Initial synchronization does not replay an old projectile as a fresh attack");
        pass("paper rotation, per-bullet age and shot deduplication/reset");
    }

    private static void monsters(MvpSprites sprites) throws java.io.IOException {
        Path assets = Path.of(System.getProperty("mvp.assets", Files.isDirectory(Path.of("FinalGame/assets")) ? "FinalGame/assets" : "assets"));
        String[] names = {"cat", "chicken", "sangchi"};
        String[] folders = {"hansung-nyang-walk-v1/", "white-chicken-walk-v2/", "sangchi-run-v5/run-"};
        int[] durations = {160, 130, 80};
        for (int kind = 0; kind < names.length; kind++) {
            for (String direction : new String[] {"down", "left", "right", "up"}) {
                String assetDirection = direction.equals("down") ? "front" : direction;
                for (int frame = 0; frame < 4; frame++) {
                    BufferedImage actual = sprites.monster(names[kind], direction, ms((long) frame * durations[kind]));
                    Path path = assets.resolve("sprites/pixel-grid-v2/friends-monsters-v1/" + folders[kind] + assetDirection + "-" + frame + ".png");
                    BufferedImage expected = ImageIO.read(path.toFile());
                    check(actual != null && actual.getWidth() == 64 && actual.getHeight() == 64, "Each monster frame must load");
                    equalPixels(actual, expected, "Native monster file and animation timing");
                }
            }
        }
        pass("latest cat, chicken v2 and sangchi v5: forty-eight native frames");
    }

    private static void keyboard() {
        AtomicLong clock = new AtomicLong();
        MvpGameScreen screen = new MvpGameScreen(clock::get, false);
        screen.enterRoom("P1", input -> true);
        screen.showLobby(new LobbySnapshot("R1", LobbySnapshot.Phase.PLAYING,
                List.of(new LobbySnapshot.Member("P1", true), new LobbySnapshot.Member("P2", true))));
        screen.showGame(new VerifiedSnapshot(1, "R1", "0".repeat(31) + "1", "mvp-1", 3, "0".repeat(64), world(0, List.of())));
        key(screen, KeyEvent.VK_W, false);
        clock.set(ms(130));
        check(screen.displayedPose("P1").walkFrame() == 1, "Actual W binding starts the walking clock");
        key(screen, KeyEvent.VK_RIGHT, false);
        check(screen.displayedPose("P1").facing() == MvpPlayerAnimation.Facing.RIGHT
                && screen.displayedPose("P1").walkFrame() == 1, "Arrow aiming does not reset walking");
        key(screen, KeyEvent.VK_RIGHT, true);
        check(screen.displayedPose("P1").facing() == MvpPlayerAnimation.Facing.UP, "Releasing aim restores W direction");
        screen.leaveRoom();
        check(screen.displayedPose("P1") == null, "Room exit clears visual state");
        pass("B key bindings drive animation facing and gait through the actual screen");
    }

    private static void actualRenderer(MvpSprites sprites, Path artifacts) throws java.io.IOException {
        MvpArenaRenderer renderer = new MvpArenaRenderer(sprites);
        GameSnapshot empty = world(0, List.of());
        GameSnapshot game = world(1, List.of(new GameSnapshot.Bullet("B1", "P1", 360, 260)));
        renderer.accept(empty, "P1", 0);
        renderer.localInput("P1", 1, 0, MvpPlayerAnimation.Facing.RIGHT, 0);
        renderer.accept(game, "P1", ms(40));
        for (String roomId : new String[] {"FIGHT_1", "FIGHT_2", "FIGHT_3"}) {
            MvpDungeonView dungeon = metadata(roomId);
            check(MvpSprites.appearance(dungeon).equals(roomId.equals("FIGHT_1") ? "cat" : roomId.equals("FIGHT_2") ? "chicken" : "sangchi"),
                    "Room artwork mapping");
            BufferedImage board = new BufferedImage(720, 420, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = board.createGraphics();
            try { renderer.paint(g, game, "P1", ms(160), dungeon); } finally { g.dispose(); }
            BufferedImage expected = sprites.player(renderer.playerPose(game.players().getFirst(), "P1", game.phase(), ms(160)));
            check(renderer.playerPose(game.players().getFirst(), "P1", game.phase(), ms(160)).walkFrame() == 1,
                    "Rendering an attack does not freeze feet");
            GameSnapshot.Player p = game.players().getFirst();
            for (int y = 0; y < 64; y++) {
                for (int x = 0; x < 64; x++) {
                    if ((expected.getRGB(x, y) >>> 24) != 0) {
                        check(board.getRGB(p.x() + 14 - 32 + x, p.y() + 28 - 60 + y) == expected.getRGB(x, y),
                                "B arena uses the native compositor and foot anchor");
                    }
                }
            }
            BufferedImage paper = renderer.projectile("B1", ms(160));
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    if ((paper.getRGB(x, y) >>> 24) != 0) {
                        check(board.getRGB(352 + x, 252 + y) == paper.getRGB(x, y), "Paper is drawn at the authoritative bullet centre");
                    }
                }
            }
            ImageIO.write(board, "png", artifacts.resolve(roomId + ".png").toFile());
        }
        check(game.players().getFirst().x() == 110 && game.bullets().getFirst().x() == 360, "Visual changes leave authoritative coordinates unchanged");
        pass("actual B arena draws composed attacks, native rotating paper and all monster appearances");
    }

    private static GameSnapshot world(long tick, List<GameSnapshot.Bullet> bullets) {
        return new GameSnapshot(tick, GameSnapshot.Phase.RUNNING, 1,
                List.of(new GameSnapshot.Player("P1", 110, 150, 100, 100), new GameSnapshot.Player("P2", 240, 200, 80, 100)),
                List.of(new GameSnapshot.Monster("M1", "chaser", 510, 260, 40, 40)), bullets);
    }

    private static MvpDungeonView metadata(String current) {
        return new MvpDungeonView(1, 1, current, 1, MvpDungeonMap.ROOMS.stream().map(room -> new MvpDungeonView.Room(
                room.id(), room.label(), room.kind(), room.mapX(), room.mapY(), true, false)).toList(), List.of());
    }

    private static void equalPixels(BufferedImage a, BufferedImage b, String message) {
        for (int y = 0; y < a.getHeight(); y++) { for (int x = 0; x < a.getWidth(); x++) { check(a.getRGB(x, y) == b.getRGB(x, y), message); } }
    }

    private static void key(MvpGameScreen screen, int key, boolean release) {
        JComponent root = screen.component();
        Object action = root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke(key, 0, release));
        root.getActionMap().get(action).actionPerformed(new ActionEvent(root, ActionEvent.ACTION_PERFORMED, action.toString()));
    }
    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
    private static void pass(String message) { System.out.println("PASS " + message); }
}
