import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriter;

/** 실제 전장 렌더러에서 적 탄의 발사·비행·충돌을 표시하고 미리보기를 남긴다. */
public final class MvpEnemyProjectileEffectsScreenTest {
    private static final String[] FAMILIES = {"cat", "vscode", "claude"};
    private static final String[] LABELS = {"한성냥이 침탄", "VS Code 오류탄", "클로드 쪽지"};
    private static final MvpPaperEffects.Kind[] IMPACTS = {MvpPaperEffects.Kind.NYANG_IMPACT,
            MvpPaperEffects.Kind.ERROR_IMPACT, MvpPaperEffects.Kind.NOTE_IMPACT};
    private MvpEnemyProjectileEffectsScreenTest() { }

    public static void main(String[] args) throws Exception {
        var sprites = new MvpSprites();
        Path output = Files.createTempDirectory(Files.createDirectories(Path.of("build/enemy-projectile-effects")), "screens-");
        frames(sprites.paperArt(), output);
        directions(sprites.paperArt());
        arena(sprites, output);
        System.out.println("ALL ENEMY PROJECTILE SCREEN TESTS PASSED: six native sheets, directions and real renderer launch/impact");
        System.out.println("ENEMY_PROJECTILE_ARTIFACTS=" + output.toAbsolutePath());
    }

    private static void frames(MvpPaperArt art, Path output) throws Exception {
        var kinds = java.util.Arrays.stream(MvpPaperEffects.Kind.values()).filter(MvpPaperEffects.Kind::enemyProjectile).toList();
        var gallery = new BufferedImage(864, kinds.size() * 128, BufferedImage.TYPE_INT_RGB);
        var g = gallery.createGraphics();
        try {
            g.setColor(new Color(35, 34, 47)); g.fillRect(0, 0, gallery.getWidth(), gallery.getHeight());
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            for (int row = 0; row < kinds.size(); row++) {
                var kind = kinds.get(row);
                g.setColor(new Color(243, 229, 207)); g.drawString(kind.asset, 12, row * 128 + 19);
                for (int frame = 0; frame < 8; frame++) {
                    var image = art.frame(kind, frame * kind.frameNanos);
                    check(image != null && image.getWidth() == 32, "Every enemy VFX frame is packaged and cached");
                    check((image.getRGB(0, 0) >>> 24) == 0, "Enemy effects keep transparent corners: " + kind);
                    g.drawImage(image, frame * 108 + 6, row * 128 + 24, 96, 96, null);
                }
            }
        } finally { g.dispose(); }
        ImageIO.write(gallery, "png", output.resolve("enemy-projectile-frames.png").toFile());
    }

    private static void directions(MvpPaperArt art) {
        for (var kind : MvpPaperEffects.Kind.values()) {
            if (!kind.enemyProjectile()) { continue; }
            var right = effect(art, kind, 0);
            var left = effect(art, kind, Math.PI);
            boolean differs = false;
            for (int y = 0; y < 100; y++) { for (int x = 0; x < 100; x++) {
                differs |= right.getRGB(x, y) != left.getRGB(x, y);
            } }
            check(differs, "The directional sheet rotates with the incoming shot: " + kind);
        }
    }

    private static BufferedImage effect(MvpPaperArt art, MvpPaperEffects.Kind kind, double angle) {
        var image = new BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        try { art.paint(g, List.of(new MvpPaperEffects.Mark(kind, 50, 50, angle, 0)), 3 * kind.frameNanos, kind.enemyRelease()); }
        finally { g.dispose(); }
        return image;
    }

    private static int impactTick(int family) {
        double radius = family == 1 ? MvpVscodeBossAttack.SHOT_RADIUS
                : family == 2 ? MvpClaudeBossAttack.PAPER_RADIUS : MvpNyangAttack.SHOT_RADIUS;
        return 8 + (int) Math.ceil((550 - radius - 170) / speed(family));
    }

    private static double speed(int family) {
        return family == 1 ? MvpVscodeBossAttack.SHOT_SPEED
                : family == 2 ? MvpClaudeBossAttack.PAPER_SPEED : MvpNyangAttack.SHOT_SPEED;
    }

    private static GameSnapshot scene(int family, int tick) {
        boolean fired = tick >= 8;
        boolean hit = tick >= impactTick(family);
        int bodyY = family == 0 ? 268 : 250;
        var pose = !fired ? null : new GameSnapshot.MonsterAttack(GameSnapshot.Facing.RIGHT,
                family == 0 ? 2 : family == 1 ? 10 : 64 + MvpClaudeBossAttack.PAPER_RELEASE_TICK);
        var owner = new GameSnapshot.Monster("M1", FAMILIES[family], 170, bodyY, 40, 600, pose);
        List<GameSnapshot.Bullet> shots = !fired || hit ? List.of() : List.of(new GameSnapshot.Bullet("B1", "M1",
                (int) Math.round(170 + (tick - 8) * speed(family)), 250, GameSnapshot.Facing.RIGHT));
        return new GameSnapshot(tick, GameSnapshot.Phase.RUNNING, 1,
                List.of(new GameSnapshot.Player("P1", 550, 236, hit ? 5 : 6, 6)), List.of(owner), shots);
    }

    private static void arena(MvpSprites sprites, Path output) throws Exception {
        var renderers = new MvpArenaRenderer[] {new MvpArenaRenderer(sprites), new MvpArenaRenderer(sprites), new MvpArenaRenderer(sprites)};
        var effects = new MvpPaperEffects[] {new MvpPaperEffects(), new MvpPaperEffects(), new MvpPaperEffects()};
        var impactGallery = new BufferedImage(720, 750, BufferedImage.TYPE_INT_RGB);
        boolean[] visible = new boolean[3];
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        try (var stream = ImageIO.createImageOutputStream(output.resolve("enemy-projectiles-preview.gif").toFile())) {
            writer.setOutput(stream); writer.prepareWriteSequence(null);
            for (int frame = 0; frame < 76; frame++) {
                long now = frame * 50_000_000L;
                var board = new BufferedImage(720, 750, BufferedImage.TYPE_INT_RGB);
                var g = board.createGraphics();
                var peaks = impactGallery.createGraphics();
                try {
                    g.setFont(sprites.font(18)); peaks.setFont(sprites.font(18));
                    for (int family = 0; family < 3; family++) {
                        var world = scene(family, frame);
                        renderers[family].accept(world, "P1", now);
                        effects[family].accept(world, MvpRoomTemplate.OPEN, now);
                        var image = MvpPaperEffectsScreenTest.render(renderers[family], world, now);
                        row(g, image, family, LABELS[family]);
                        if (frame == impactTick(family) + 2) {
                            var expected = IMPACTS[family];
                            visible[family] = effects[family].active(now).stream().anyMatch(mark -> mark.kind() == expected);
                            row(peaks, image, family, LABELS[family]);
                        }
                    }
                } finally { g.dispose(); peaks.dispose(); }
                MvpPaperEffectsScreenTest.writeGifFrame(writer, board, 5, frame == 0);
            }
            writer.endWriteSequence();
        } finally { writer.dispose(); }
        for (int family = 0; family < 3; family++) { check(visible[family], "The actual arena displays its enemy impact: " + FAMILIES[family]); }
        ImageIO.write(impactGallery, "png", output.resolve("enemy-projectiles-arena.png").toFile());
    }

    private static void row(java.awt.Graphics2D g, BufferedImage image, int row, String label) {
        g.setColor(new Color(35, 34, 47)); g.fillRect(0, row * 250, 720, 30);
        g.setColor(new Color(243, 229, 207)); g.drawString(label, 14, row * 250 + 22);
        g.drawImage(image, 0, row * 250 + 30, 720, row * 250 + 250, 0, 120, 720, 340, null);
    }

    private static void check(boolean condition, String reason) { if (!condition) { throw new AssertionError(reason); } }
}
