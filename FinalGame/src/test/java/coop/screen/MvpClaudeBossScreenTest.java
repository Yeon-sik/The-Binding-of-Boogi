import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/** 원본 스프라이트, 광선 기준점과 실제 두 페이즈 화면을 검사한다. */
public final class MvpClaudeBossScreenTest {
    private MvpClaudeBossScreenTest() { }
    private static final int[] PAPER_START = {0,120,260,410,580,780,870,950,1110};
    private static final int[] BEAM_START = {0,120,260,420,590,770,820,920,1060,1190,1290,1430};
    private static final int[] SLAM_START = {0,110,240,390,560,790,840,910,1000,1100,1220,1370};
    private static final int[] TRANSFORM_START = {0,160,320,490,660,840,910,1030,1170,1310,1450,1570};

    public static void main(String[] args) throws Exception {
        Path output = Files.createTempDirectory(Files.createDirectories(Path.of("build/claude-boss")), "screens-");
        SwingUtilities.invokeAndWait(() -> {
            try {
                var sprites = new MvpSprites();
                check(sprites.claudeArt() != null, "All twenty-four Claude runtime assets load");
                frames(sprites.claudeArt());
                beamAnchors(sprites.claudeArt());
                actualScenes(output);
            } catch (IOException error) { throw new AssertionError(error); }
        });
        System.out.println("ALL CLAUDE SCREEN TESTS PASSED: native phase frames, four eye anchors, attacks, two-hit slam combo, orbit layers and death");
        System.out.println("CLAUDE_ARTIFACTS=" + output.toAbsolutePath());
    }

    private static void frames(MvpClaudeBossArt art) throws IOException {
        for (boolean second : new boolean[] {false, true}) {
            checkFrames(art, second, MvpClaudeBossAttack.Pattern.PAPER,
                    second ? "phase2/paper-attack-sheet.png" : "attack/attack-front-sheet.png", 3, PAPER_START);
            checkFrames(art, second, MvpClaudeBossAttack.Pattern.BEAM,
                    second ? "phase2/beam-4dir-sheet.png" : "beam/beam-4dir-sheet.png", 4, BEAM_START);
            checkFrames(art, second, MvpClaudeBossAttack.Pattern.SLAM_PLUS,
                    second ? "phase2/slam-sheet.png" : "slam/slam-front-sheet.png", 4, SLAM_START);
        }
        checkFrames(art, true, MvpClaudeBossAttack.Pattern.TRANSFORM, "phase2/transition-sheet.png", 4, TRANSFORM_START);
        equal(art.projectile(), image("attack/torn-note.png"));
        var sheet = image("death/death-front-sheet.png");
        int[] deathStart = {0,90,200,330,480,650};
        for (int i = 0; i < deathStart.length; i++) { equal(art.death(deathStart[i] * 1_000_000L).image(), sheet.getSubimage(i * 128, 0, 128, 144)); }
    }

    private static void checkFrames(MvpClaudeBossArt art, boolean second, MvpClaudeBossAttack.Pattern pattern,
            String path, int columns, int[] starts) throws IOException {
        var sheet = image(path);
        for (var facing : GameSnapshot.Facing.values()) {
            for (int frame = 0; frame < starts.length; frame++) {
                var monster = monster(pattern, (starts[frame] + 49) / 50, facing, second);
                var actual = art.body(monster, false, facing, 0, -1);
                int index = pattern == MvpClaudeBossAttack.Pattern.BEAM ? facing.ordinal() * 12 + frame : frame;
                check(actual.footY() == 132, "Every Claude frame has the same authored foot anchor");
                equal(actual.image(), sheet.getSubimage(index % columns * 128, index / columns * 144, 128, 144));
            }
        }
    }

    private static void beamAnchors(MvpClaudeBossArt art) throws IOException {
        int[][] eyes = {{63,46},{49,38},{77,38},{63,28}};
        int[][] anchors = {{36,15},{208,36},{15,35},{35,208}};
        for (boolean second : new boolean[] {false, true}) {
            var sheet = image(second ? "phase2/beam-effects-sheet.png" : "beam/beam-4dir-effects-sheet.png");
            for (var facing : GameSnapshot.Facing.values()) {
                int direction = facing.ordinal(), index = direction * 12 + 5;
                var source = sheet.getSubimage(index % 4 * 224, index / 4 * 224, 224, 224);
                var expected = new BufferedImage(798, 462, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = expected.createGraphics();
                try {
                    nearest(g);
                    double x = 400 + (eyes[direction][0] - 64) * 1.5;
                    double y = 200 + (eyes[direction][1] - 78) * 1.5;
                    g.drawImage(source, (int) Math.round(x - anchors[direction][0] * 1.5),
                            (int) Math.round(y - anchors[direction][1] * 1.5), 336, 336, null);
                } finally { g.dispose(); }
                var actual = new BufferedImage(798, 462, BufferedImage.TYPE_INT_ARGB);
                g = actual.createGraphics();
                try { nearest(g); art.paintEffects(g, monster(MvpClaudeBossAttack.Pattern.BEAM, 16, facing, second), MvpRoomGrid.DUNGEON); }
                finally { g.dispose(); }
                equal(actual, expected);
            }
        }
    }

    private static void actualScenes(Path output) throws IOException {
        var clock = new AtomicLong();
        var screen = new MvpGameScreen(clock::get, false);
        var practice = MvpLocalPreview.Session.claudePractice(screen);
        practice.restart(); practice.setPaused(true);
        long before = practice.snapshot().tick(); practice.step();
        check(practice.snapshot().tick() == before && practice.snapshot().monsters().getFirst().kindId().equals("claude"),
                "The new practice shortcut enters a real Claude room and can wait for the player");
        save(screen, output.resolve("practice.png"));
        screen.leaveRoom();

        for (var wanted : List.of(MvpClaudeBossAttack.Pattern.PAPER, MvpClaudeBossAttack.Pattern.BEAM, MvpClaudeBossAttack.Pattern.SLAM_PLUS)) {
            var driver = MvpClaudeBossAttackTest.startedBoss();
            var pattern = positionFor(driver, wanted);
            driver.submit("P1", new GameInput.Move(0, 0));
            attach(screen, driver);
            boolean warning = false, fired = false;
            for (int tick = 0; tick < 36; tick++) {
                var game = MvpClaudeBossAttackTest.game(driver);
                var time = MvpClaudeBossAttack.timeline(game.monsters().getFirst().attack());
                publish(screen, game, clock);
                if (time.pattern() == pattern && time.elapsed() == 12 && !warning) { save(screen, output.resolve(pattern.name().toLowerCase() + "-warning.png")); warning = true; }
                int impact = pattern.slam() ? 23 : 20;
                if (time.pattern() == pattern && time.elapsed() == impact && !fired) { save(screen, output.resolve(pattern.name().toLowerCase() + "-attack.png")); fired = true; }
                driver.step();
            }
            check(warning && fired, "The live game produces both warning and attack views for " + pattern);
            screen.leaveRoom();
        }

        comboScenes(screen, clock, output);

        var driver = MvpClaudeBossAttackTest.startedBoss();
        attach(screen, driver);
        boolean transformation = false, awakened = false;
        for (int tick = 0; tick < 300 && !MvpClaudeBossAttackTest.game(driver).monsters().isEmpty(); tick++) {
            var game = MvpClaudeBossAttackTest.game(driver);
            var time = MvpClaudeBossAttack.timeline(game.monsters().getFirst().attack());
            publish(screen, game, clock);
            if (time.pattern() == MvpClaudeBossAttack.Pattern.TRANSFORM && time.elapsed() == 20) {
                save(screen, output.resolve("transform.png")); transformation = true;
            }
            if (time.phaseTwo() && time.pattern() == MvpClaudeBossAttack.Pattern.PAPER && time.elapsed() == 20) {
                save(screen, output.resolve("awakened-volley.png")); awakened = true;
            }
            MvpClaudeBossAttackTest.attackStep(driver);
        }
        check(transformation, "A real damage threshold displays the authored transformation");
        check(awakened, "The awakened five-note attack and orbiting papers appear in a live battle");
        check(MvpClaudeBossAttackTest.game(driver).monsters().isEmpty(), "The actual fight can defeat Claude");
        publish(screen, MvpClaudeBossAttackTest.game(driver), clock);
        check(screen.resultAnimationMillisRemaining() == 880, "Claude uses its own 880ms defeat animation");
        clock.addAndGet(480_000_000L); save(screen, output.resolve("defeat.png"));
        screen.leaveRoom();
    }

    private static void comboScenes(MvpGameScreen screen, AtomicLong clock, Path output) throws IOException {
        var driver = MvpClaudeBossAttackTest.startedBoss();
        for (int i = 0; i < 220 && !MvpClaudeBossAttack.timeline(MvpClaudeBossAttackTest.boss(driver).attack()).phaseTwo(); i++) {
            MvpClaudeBossAttackTest.attackStep(driver);
        }
        check(MvpClaudeBossAttack.timeline(MvpClaudeBossAttackTest.boss(driver).attack()).phaseTwo(), "Real shots awaken the combo battle");
        var firstPattern = positionFor(driver, MvpClaudeBossAttack.Pattern.SLAM_PLUS);
        driver.submit("P1", new GameInput.Move(0, 0));
        attach(screen, driver);
        var original = MvpClaudeBossAttackTest.boss(driver);
        long startedAt = MvpClaudeBossAttackTest.game(driver).tick() - MvpClaudeBossAttack.timeline(original.attack()).elapsed();
        int captured = 0;
        boolean boundary = false;
        while (MvpClaudeBossAttackTest.game(driver).tick() < startedAt + 66) {
            var game = MvpClaudeBossAttackTest.game(driver);
            var boss = game.monsters().getFirst();
            var time = MvpClaudeBossAttack.timeline(boss.attack());
            int hit = game.tick() < startedAt + 33 ? 0 : 1;
            check(time != null && time.phaseTwo() && time.pattern().slam()
                    && (hit == 0 ? time.pattern() == firstPattern : time.pattern() != firstPattern)
                    && time.elapsed() == game.tick() - startedAt - hit * 33,
                    "The actual module chains exactly two opposite layouts without an idle frame");
            check(boss.x() == original.x() && boss.y() == original.y(), "The boss never walks between combo hits");
            if (hit == 1 && time.elapsed() == 0) { boundary = true; }
            publish(screen, game, clock);
            if (time.elapsed() == 12 || time.elapsed() == 23) {
                save(screen, output.resolve("combo-" + (hit + 1) + "-" + time.pattern().name().toLowerCase()
                        + (time.elapsed() == 12 ? "-warning.png" : "-impact.png")));
                captured++;
            }
            driver.step();
        }
        check(boundary && captured == 4, "Both hits show their own native warning and impact frames");
        check(MvpClaudeBossAttack.idle(MvpClaudeBossAttackTest.boss(driver).attack()), "Recovery starts only after the second hit");
        screen.leaveRoom();
    }

    private static MvpClaudeBossAttack.Pattern positionFor(GameModuleDriver<MvpGameModule.State> driver, MvpClaudeBossAttack.Pattern wanted) {
        for (int i = 0; i < 220; i++) {
            var boss = MvpClaudeBossAttackTest.boss(driver);
            var time = MvpClaudeBossAttack.timeline(boss.attack());
            if ((time.pattern() == wanted || wanted.slam() && time.pattern().slam()) && time.elapsed() < 8) { return time.pattern(); }
            var player = MvpClaudeBossAttackTest.game(driver).players().getFirst();
            int tx = wanted == MvpClaudeBossAttack.Pattern.BEAM ? boss.x() - 250 : wanted.slam() ? boss.x() + 40 : 48;
            int ty = wanted == MvpClaudeBossAttack.Pattern.BEAM ? boss.y() - 60 : wanted.slam() ? boss.y() + 120 : 193;
            int dx = tx - player.x() - 14, dy = ty - player.y() - 14;
            driver.submit("P1", new GameInput.Move(Math.abs(dx) > 8 ? Integer.signum(dx) : 0, Math.abs(dy) > 8 ? Integer.signum(dy) : 0)); driver.step();
        }
        throw new AssertionError("Could not position for " + wanted);
    }

    private static void attach(MvpGameScreen screen, GameModuleDriver<MvpGameModule.State> driver) {
        screen.enterRoom("P1", input -> { driver.submit("P1", input); return true; });
        screen.showLobby(new LobbySnapshot("R1", LobbySnapshot.Phase.PLAYING,
                List.of(new LobbySnapshot.Member("P1", true), new LobbySnapshot.Member("P2", true))));
    }

    private static void publish(MvpGameScreen screen, GameSnapshot game, AtomicLong clock) {
        clock.addAndGet(50_000_000L);
        screen.showGame(new VerifiedSnapshot(1, "R1", "4".repeat(32), MvpGameModule.RANDOM_PLAN.rulesVersion(), 1, "0".repeat(64), game));
    }

    private static GameSnapshot.Monster monster(MvpClaudeBossAttack.Pattern pattern, int elapsed, GameSnapshot.Facing facing, boolean second) {
        return new GameSnapshot.Monster("M1", "claude", 400, 200, second ? 300 : 600, 600,
                new GameSnapshot.MonsterAttack(facing, (second ? 512 : 0) + pattern.ordinal() * 64 + elapsed));
    }

    private static BufferedImage image(String path) throws IOException {
        Path assets = Files.isDirectory(Path.of("FinalGame/assets")) ? Path.of("FinalGame/assets") : Path.of("assets");
        return ImageIO.read(assets.resolve("sprites/pixel-grid-v2/bosses/claude-v1/" + path).toFile());
    }

    private static void save(MvpGameScreen screen, Path path) throws IOException {
        var root = screen.component(); root.setSize(1120, 900); layout(root);
        var image = new BufferedImage(1120, 900, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try { root.printAll(g); } finally { g.dispose(); }
        ImageIO.write(image, "png", path.toFile());
    }
    private static void layout(Container parent) {
        parent.doLayout(); for (Component child : parent.getComponents()) { if (child instanceof Container nested) { layout(nested); } }
    }
    private static void nearest(Graphics2D g) { g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR); }
    private static void equal(BufferedImage actual, BufferedImage expected) {
        check(actual.getWidth() == expected.getWidth() && actual.getHeight() == expected.getHeight(), "Native sprite dimensions");
        for (int y = 0; y < actual.getHeight(); y++) {
            for (int x = 0; x < actual.getWidth(); x++) { check(actual.getRGB(x, y) == expected.getRGB(x, y), "Native sprite pixels and anchor"); }
        }
    }
    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
