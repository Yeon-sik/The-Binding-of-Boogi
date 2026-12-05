import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/** 원본 공격 시트와 실제 보스 연습 화면을 함께 검사한다. */
public final class MvpVscodeBossScreenTest {
    private MvpVscodeBossScreenTest() { }

    public static void main(String[] args) throws Exception {
        Path output = Files.createTempDirectory(Files.createDirectories(Path.of("build/vscode-boss")), "screens-");
        SwingUtilities.invokeAndWait(() -> {
            try {
                var sprites = new MvpSprites();
                check(sprites.vscodeArt() != null, "All eleven attack assets load together");
                nativeFrames(sprites.vscodeArt());
                groundAnchors(sprites.vscodeArt());
                actualRenderer(sprites, output);
                practiceScreen(output);
            } catch (IOException error) { throw new AssertionError(error); }
        });
        System.out.println("ALL VS CODE BOSS SCREEN TESTS PASSED: native attack frames, ground anchors, damage poses and practice UI");
        System.out.println("BOSS_ARTIFACTS=" + output.toAbsolutePath());
    }

    private static void nativeFrames(MvpVscodeBossArt art) throws IOException {
        for (var pattern : MvpVscodeBossAttack.Pattern.values()) {
            int[] elapsed = switch (pattern) {
                case ERROR_SHOT -> new int[] {0, 2, 4, 7, 10, 12, 15};
                case CABLE_SLAM -> new int[] {0, 2, 4, 7, 18, 20, 23};
                case CABLE_SWEEP -> new int[] {0, 2, 4, 7, 14, 16, 19};
            };
            for (var facing : GameSnapshot.Facing.values()) {
                String sheet = switch (pattern) {
                    case ERROR_SHOT -> "attack/attack-front-sheet.png";
                    case CABLE_SLAM -> facing == GameSnapshot.Facing.LEFT || facing == GameSnapshot.Facing.UP
                            ? "slam/slam-left-arm-sheet.png" : "slam/slam-front-sheet.png";
                    case CABLE_SWEEP -> "sweep/sweep-front-sheet.png";
                };
                BufferedImage expected = image(sheet);
                for (int frame = 0; frame < elapsed.length; frame++) {
                    var body = art.body(new GameSnapshot.MonsterAttack(facing, pattern.ordinal() * 32 + elapsed[frame]));
                    check(body.footY() == 132, "Every attack pose preserves the native foot anchor");
                    equalPixels(body.image(), expected.getSubimage(frame * 144, 0, 144, 144));
                }
            }
        }
        equalPixels(art.projectile(), image("attack/error-shot.png"));
    }

    private static void groundAnchors(MvpVscodeBossArt art) throws IOException {
        // 첫 예고에는 중심 원 하나만 있으므로 원본의 접지점을 독립적으로 비교할 수 있다.
        compareGround(art, 32, "slam/slam-warning-sheet.png", 0, 56, 64, 28, 34, 370.5, 247.5);
        compareGround(art, 64, "sweep/sweep-warning-sheet.png", 0, 168, 88, 84, 18, 300, 247.5);
        compareGround(art, 71, "sweep/sweep-warning-sheet.png", 1, 168, 88, 84, 18, 300, 247.5);
        compareGround(art, 78, "sweep/sweep-trail-sheet.png", 0, 168, 88, 84, 18, 300, 247.5);
        compareGround(art, 80, "sweep/sweep-trail-sheet.png", 1, 168, 88, 84, 18, 300, 247.5);
        compareGround(art, 82, "sweep/sweep-trail-sheet.png", 2, 168, 88, 84, 18, 300, 247.5);
    }

    private static void compareGround(MvpVscodeBossArt art, int timeline, String file, int frame,
            int width, int height, int anchorX, int anchorY, double x, double y) throws IOException {
        var expected = new BufferedImage(798, 462, BufferedImage.TYPE_INT_ARGB);
        var actual = new BufferedImage(798, 462, BufferedImage.TYPE_INT_ARGB);
        var nativeFrame = image(file).getSubimage(frame * width, 0, width, height);
        Graphics2D g = expected.createGraphics();
        try {
            nearest(g);
            g.drawImage(nativeFrame, (int) Math.round(x - anchorX * 1.5), (int) Math.round(y - anchorY * 1.5),
                    (int) Math.round(width * 1.5), (int) Math.round(height * 1.5), null);
        } finally { g.dispose(); }
        g = actual.createGraphics();
        try { nearest(g); art.paintGround(g, monster(timeline, 400), MvpRoomGrid.DUNGEON); }
        finally { g.dispose(); }
        equalPixels(actual, expected);
    }

    private static void actualRenderer(MvpSprites sprites, Path output) throws IOException {
        var source = MvpVscodeBossAttackTest.startedBoss().snapshot().orElseThrow();
        var renderer = new MvpArenaRenderer(sprites);
        var pose = new GameSnapshot.MonsterAttack(GameSnapshot.Facing.DOWN, 7);
        var before = new GameSnapshot(source.tick(), source.phase(), 1, source.players(),
                List.of(monster(7, 400)), List.of(), source.dungeon());
        var shot = new GameSnapshot.Bullet("B1", "M1", 160, 190, GameSnapshot.Facing.LEFT);
        var damaged = new GameSnapshot(source.tick() + 1, source.phase(), 1, source.players(),
                List.of(monster(7, 380)), List.of(shot), source.dungeon());
        renderer.accept(before, "P1", 0);
        renderer.accept(damaged, "P1", 50_000_000L);
        var board = new BufferedImage(798, 462, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = board.createGraphics();
        try { renderer.paint(g, damaged, "P1", 50_000_000L, MvpDungeonView.from(damaged)); }
        finally { g.dispose(); }
        var body = sprites.vscodeArt().body(pose);
        var scaled = new BufferedImage(216, 216, BufferedImage.TYPE_INT_ARGB);
        g = scaled.createGraphics();
        try {
            nearest(g); g.drawImage(body.image(), 0, 0, 216, 216, null);
            // 공격 본체는 유지하고, 그 위에 새 명중 효과가 합성된다.
            var hit = damaged.monsters().getFirst();
            sprites.paperArt().paint(g, List.of(new MvpPaperEffects.Mark(MvpPaperEffects.Kind.HIT,
                    hit.x() - 192, hit.y() - 57, 0, 50_000_000L)), 50_000_000L, false);
        }
        finally { g.dispose(); }
        opaquePixels(board, scaled, 192, 57);
        var projectile = new BufferedImage(36, 36, BufferedImage.TYPE_INT_ARGB);
        g = projectile.createGraphics();
        try { nearest(g); g.drawImage(image("attack/error-shot.png"), 0, 0, 36, 36, null); }
        finally { g.dispose(); }
        opaquePixels(board, projectile, 142, 172);
        ImageIO.write(board, "png", output.resolve("attack-under-fire.png").toFile());
    }

    private static GameSnapshot.Monster monster(int timeline, int hp) {
        return new GameSnapshot.Monster("M1", "vscode", 300, 180, hp, 400,
                new GameSnapshot.MonsterAttack(GameSnapshot.Facing.DOWN, timeline));
    }

    private static void practiceScreen(Path output) throws IOException {
        var clock = new AtomicLong();
        var screen = new MvpGameScreen(clock::get, false);
        var session = MvpLocalPreview.Session.bossPractice(screen);
        session.restart();
        check(session.snapshot().roomVisit().roomId().equals("BOSS") && session.snapshot().monsters().size() == 1,
                "The practice shortcut reaches a real boss through the starting room");
        session.setPaused(true);
        long initialTick = session.snapshot().tick(); session.step();
        check(session.snapshot().tick() == initialTick, "The player can inspect the practice room before starting");
        session.setPaused(false);
        Set<String> captures = new HashSet<>();
        screen.leaveRoom();
        for (var pattern : MvpVscodeBossAttack.Pattern.values()) {
            var driver = MvpVscodeBossAttackTest.startedBoss();
            if (pattern != MvpVscodeBossAttack.Pattern.ERROR_SHOT) { MvpVscodeBossAttackTest.positionForPattern(driver, pattern); }
            screen.enterRoom("P1", input -> { driver.submit("P1", input); return true; });
            screen.showLobby(new LobbySnapshot("R1", LobbySnapshot.Phase.PLAYING,
                    List.of(new LobbySnapshot.Member("P1", true), new LobbySnapshot.Member("P2", true))));
            for (int tick = 0; tick < 40; tick++) {
                clock.addAndGet(50_000_000L);
                var game = driver.snapshot().orElseThrow();
                screen.showGame(new VerifiedSnapshot(1, "R1", "4".repeat(32), MvpGameModule.RANDOM_PLAN.rulesVersion(), 1, "0".repeat(64), game));
                var time = MvpVscodeBossAttack.timeline(game.monsters().getFirst().attack());
                if (time != null && time.pattern() == pattern) {
                    String label = switch (pattern) {
                        case ERROR_SHOT -> time.elapsed() == 8 ? "error-warning" : time.elapsed() == 16 ? "error-shot" : null;
                        case CABLE_SLAM -> time.elapsed() == 16 ? "slam-warning" : time.elapsed() == 21 ? "slam-wave" : null;
                        case CABLE_SWEEP -> time.elapsed() == 12 ? "sweep-warning" : time.elapsed() == 16 ? "sweep-wave" : null;
                    };
                    if (label != null && captures.add(label)) { save(screen, output.resolve(label + ".png")); }
                }
                driver.step();
            }
            screen.leaveRoom();
        }
        check(captures.size() == 6, "The actual game and screen display three position-selected warning and release pairs");
    }

    private static BufferedImage image(String file) throws IOException {
        Path assets = Files.isDirectory(Path.of("FinalGame/assets")) ? Path.of("FinalGame/assets") : Path.of("assets");
        return ImageIO.read(assets.resolve("sprites/pixel-grid-v2/bosses/vscode-v1/" + file).toFile());
    }

    private static void save(MvpGameScreen screen, Path path) throws IOException {
        var root = screen.component(); root.setSize(1040, 826); layout(root);
        var image = new BufferedImage(1040, 826, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try { root.printAll(g); } finally { g.dispose(); }
        ImageIO.write(image, "png", path.toFile());
    }

    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) { if (child instanceof Container nested) { layout(nested); } }
    }

    private static void nearest(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
    }

    private static void opaquePixels(BufferedImage actual, BufferedImage expected, int left, int top) {
        for (int y = 0; y < expected.getHeight(); y++) {
            for (int x = 0; x < expected.getWidth(); x++) {
                int pixel = expected.getRGB(x, y);
                if ((pixel >>> 24) == 255) { check(actual.getRGB(left + x, top + y) == pixel, "The renderer preserves native attack and projectile pixels"); }
            }
        }
    }

    private static void equalPixels(BufferedImage actual, BufferedImage expected) {
        check(actual.getWidth() == expected.getWidth() && actual.getHeight() == expected.getHeight(), "Native frame dimensions");
        for (int y = 0; y < actual.getHeight(); y++) {
            for (int x = 0; x < actual.getWidth(); x++) { check(actual.getRGB(x, y) == expected.getRGB(x, y), "Native frame pixels and timing"); }
        }
    }

    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
