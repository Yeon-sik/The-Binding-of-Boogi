import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import javax.imageio.IIOImage;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadataNode;

public final class MvpPaperEffectsScreenTest {
    private MvpPaperEffectsScreenTest() { }

    public static void main(String[] args) throws Exception {
        var sprites = new MvpSprites();
        var art = sprites.paperArt();
        Path output = Files.createTempDirectory(Files.createDirectories(Path.of("build/paper-effects")), "screens-");
        var gallery = new BufferedImage(864, MvpPaperEffects.Kind.values().length * 128, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = gallery.createGraphics();
        try {
            g.setColor(new Color(35, 34, 47)); g.fillRect(0, 0, gallery.getWidth(), gallery.getHeight());
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.setFont(sprites.font(15));
            for (var kind : MvpPaperEffects.Kind.values()) {
                int row = kind.ordinal() * 128;
                g.setColor(new Color(243, 229, 207)); g.drawString(kind.asset, 12, row + 19);
                check(art.frame(kind, -1) == null && art.frame(kind, kind.duration()) == null, "Effects have a finite visible interval");
                boolean changed = false;
                var first = art.frame(kind, 0);
                check(first != null && first.getWidth() == kind.frameSize && first.getHeight() == kind.frameSize,
                        "Every sheet loads at its intended logical size");
                for (int frame = 0; frame < 8; frame++) {
                    var image = art.frame(kind, frame * kind.frameNanos);
                    check(image == art.frame(kind, frame * kind.frameNanos), "Animation frames are cached");
                    check((image.getRGB(0, 0) >>> 24) == 0, "Sprite corners preserve genuine transparency: " + kind.asset + " frame " + frame);
                    changed |= different(first, image);
                    g.drawImage(image, frame * 108 + 6, row + 24, 96, 96, null);
                }
                check(changed, "Every sheet has actual animation");
            }
        } finally { g.dispose(); }
        ImageIO.write(gallery, "png", output.resolve("paper-effects-frames.png").toFile());
        animation(sprites, output);
        bloodFrames(art);
        painting(art);
        actualRenderer(sprites, output);
        enemyDeath(sprites, output);
        attachedEffects(art);
        statusPreview(sprites, output);
        System.out.println("ALL PAPER EFFECT SCREEN TESTS PASSED: native frames, death bursts, player rewards, following and status animations");
        System.out.println("PAPER_EFFECT_ARTIFACTS=" + output.toAbsolutePath());
    }

    private static void animation(MvpSprites sprites, Path output) throws Exception {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        try (var stream = ImageIO.createImageOutputStream(output.resolve("paper-effects-preview.gif").toFile())) {
            writer.setOutput(stream);
            writer.prepareWriteSequence(null);
            for (int frame = 0; frame < 30; frame++) {
                int width = MvpPaperEffects.Kind.values().length * 160;
                var board = new BufferedImage(width, 160, BufferedImage.TYPE_INT_RGB);
                var g = board.createGraphics();
                try {
                    g.setColor(new Color(35, 34, 47)); g.fillRect(0, 0, width, 160);
                    g.setFont(sprites.font(16));
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                    for (var kind : MvpPaperEffects.Kind.values()) {
                        int x = kind.ordinal() * 160;
                        g.setColor(new Color(243, 229, 207)); g.drawString(kind.asset, x + 14, 25);
                        var image = sprites.paperArt().frame(kind, frame * 20_000_000L);
                        if (image != null) { g.drawImage(image, x + 32, 45, 96, 96, null); }
                    }
                } finally { g.dispose(); }
                writeGifFrame(writer, board, 2, frame == 0);
            }
            writer.endWriteSequence();
        } finally { writer.dispose(); }
    }

    static void writeGifFrame(ImageWriter writer, BufferedImage board, int delay, boolean first) throws Exception {
        var parameters = writer.getDefaultWriteParam();
        var metadata = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(board), parameters);
        String format = metadata.getNativeMetadataFormatName();
        var root = (IIOMetadataNode) metadata.getAsTree(format);
        var control = (IIOMetadataNode) root.getElementsByTagName("GraphicControlExtension").item(0);
        control.setAttribute("disposalMethod", "none");
        control.setAttribute("userInputFlag", "FALSE");
        control.setAttribute("transparentColorFlag", "FALSE");
        control.setAttribute("delayTime", Integer.toString(delay));
        control.setAttribute("transparentColorIndex", "0");
        if (first) {
            var extensions = new IIOMetadataNode("ApplicationExtensions");
            var loop = new IIOMetadataNode("ApplicationExtension");
            loop.setAttribute("applicationID", "NETSCAPE"); loop.setAttribute("authenticationCode", "2.0");
            loop.setUserObject(new byte[] {1, 0, 0}); extensions.appendChild(loop); root.appendChild(extensions);
        }
        metadata.setFromTree(format, root);
        writer.writeToSequence(new IIOImage(board, null, metadata), parameters);
    }

    private static void enemyDeath(MvpSprites sprites, Path output) throws Exception {
        var player = new GameSnapshot.Player("P1", 100, 100, 6, 6);
        var enemies = List.of(new GameSnapshot.Monster("M1", "cat", 280, 220, 20, 40),
                new GameSnapshot.Monster("M2", "chicken", 430, 220, 20, 40),
                new GameSnapshot.Monster("M3", "sangchi", 580, 220, 20, 40));
        var before = new GameSnapshot(0, GameSnapshot.Phase.RUNNING, 1, List.of(player), enemies, List.of());
        var after = new GameSnapshot(1, GameSnapshot.Phase.RUNNING, 1, List.of(player), List.of(), List.of());
        var renderer = new MvpArenaRenderer(sprites);
        renderer.accept(before, "P1", 0);
        renderer.accept(after, "P1", 50_000_000L);
        var clean = render(new MvpArenaRenderer(sprites), after, 150_000_000L);
        var puff = render(renderer, after, 150_000_000L);
        for (var enemy : enemies) {
            boolean visible = false;
            for (int y = enemy.y() - 62; y < enemy.y() + 34; y++) {
                for (int x = enemy.x() - 48; x < enemy.x() + 48; x++) {
                    visible |= clean.getRGB(x, y) != puff.getRGB(x, y);
                }
            }
            check(visible, "The actual renderer shows the defeat cloud for " + enemy.kindId());
        }
        check(different(clean, render(renderer, after, 650_000_000L)), "The impact leaves a short-lived blood stain");
        check(!different(clean, render(renderer, after, 50_000_000L + MvpPaperEffects.Kind.ENEMY_DEATH.duration())),
                "The blood stain fades completely after its lifetime");
        ImageIO.write(puff, "png", output.resolve("enemy-death-arena.png").toFile());
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        try (var stream = ImageIO.createImageOutputStream(output.resolve("enemy-death-preview.gif").toFile())) {
            writer.setOutput(stream); writer.prepareWriteSequence(null);
            var replay = new MvpArenaRenderer(sprites);
            replay.accept(before, "P1", 0);
            for (int frame = 0; frame < 65; frame++) {
                long now = frame * 40_000_000L;
                if (frame == 8) { replay.accept(after, "P1", now); }
                writeGifFrame(writer, render(replay, frame < 8 ? before : after, now), 4, frame == 0);
            }
            writer.endWriteSequence();
        } finally { writer.dispose(); }
    }

    private static void bloodFrames(MvpPaperArt art) {
        var kind = MvpPaperEffects.Kind.ENEMY_DEATH;
        int red = 0;
        for (int i = 0; i < 4; i++) { red += redPixels(art.frame(kind, i * kind.frameNanos)); }
        check(red > 80 && redPixels(art.frame(kind, 7 * kind.frameNanos)) > 20,
                "The death animation has a red burst and a visible final blood puddle");
        check(art.frame(kind, 7 * kind.frameNanos) == art.frame(kind, 10 * kind.frameNanos),
                "The puddle holds its cached final frame");
        var mark = new MvpPaperEffects.Mark(kind, 80, 60, 0, 0);
        check(opaque(effectLayer(art, mark, 0, false)) > 0, "The initial burst is in front of actors");
        check(opaque(effectLayer(art, mark, 600_000_000L, false)) == 0,
                "Settled blood cannot cover actors in the foreground layer");
        var stain = effectLayer(art, mark, 600_000_000L, true);
        var fading = effectLayer(art, mark, kind.duration() - 250_000_000L, true);
        check(opaque(stain) > 0 && alphaSum(fading) > 0 && alphaSum(fading) < alphaSum(stain),
                "Floor blood fades during its final half second");
        check(opaque(effectLayer(art, mark, kind.duration(), true)) == 0, "Expired blood leaves no pixels");
    }

    private static BufferedImage effectLayer(MvpPaperArt art, MvpPaperEffects.Mark mark, long now, boolean behind) {
        var image = new BufferedImage(160, 160, BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        try { art.paint(g, List.of(mark), now, behind); } finally { g.dispose(); }
        return image;
    }

    private static void attachedEffects(MvpPaperArt art) {
        var mark = new MvpPaperEffects.Mark(MvpPaperEffects.Kind.HEAL, 0, -40, 0, 0, "P1");
        var owner = new GameSnapshot.Player("P1", 80, 140, 6, 6);
        var other = new GameSnapshot.Player("P2", 300, 140, 6, 6);
        var before = playerEffectLayer(art, mark, List.of(owner, other));
        var moved = new GameSnapshot.Player("P1", 170, 160, 6, 6);
        var after = playerEffectLayer(art, mark, List.of(other, moved));
        var bounds = alphaBounds(before);
        check(!bounds.isEmpty(), "An attached player effect is visible");
        bounds.translate(90, 20);
        check(bounds.equals(alphaBounds(after)), "The effect follows the displayed owner even when player rows reorder");
        check(!different(before, playerEffectLayer(art, mark, List.of(new GameSnapshot.Player("P2", 260, 180, 6, 6), owner))),
                "A moving teammate cannot drag another player's effect");
        check(opaque(playerEffectLayer(art, mark, List.of(other))) == 0
                && opaque(playerEffectLayer(art, mark, List.of(new GameSnapshot.Player("P1", 80, 140, 0, 6)))) == 0,
                "Missing and downed owners leave no floating player effect");
    }

    private static BufferedImage playerEffectLayer(MvpPaperArt art, MvpPaperEffects.Mark mark, List<GameSnapshot.Player> players) {
        var image = new BufferedImage(420, 300, BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        try { art.paint(g, List.of(mark), 130_000_000L, false, players); } finally { g.dispose(); }
        return image;
    }

    private static java.awt.Rectangle alphaBounds(BufferedImage image) {
        int left = image.getWidth(), top = image.getHeight(), right = -1, bottom = -1;
        for (int y = 0; y < image.getHeight(); y++) { for (int x = 0; x < image.getWidth(); x++) {
            if ((image.getRGB(x, y) >>> 24) == 0) { continue; }
            left = Math.min(left, x); top = Math.min(top, y);
            right = Math.max(right, x); bottom = Math.max(bottom, y);
        } }
        return right < 0 ? new java.awt.Rectangle() : new java.awt.Rectangle(left, top, right - left + 1, bottom - top + 1);
    }

    private static GameSnapshot statusWorld(int phase) {
        var player = new GameSnapshot.Player("P1", 300, 240, phase > 0 ? 6 : 3, 6, phase >= 2 ? 10 : 0, 0,
                phase >= 3 ? List.of("last-bandage", "red-pen") : List.of("last-bandage"), phase >= 4 ? 0 : 1);
        return new GameSnapshot(phase, GameSnapshot.Phase.RUNNING, 1,
                List.of(player, new GameSnapshot.Player("P2", 520, 240, 6, 6)), List.of(), List.of());
    }

    private static void statusPreview(MvpSprites sprites, Path output) throws Exception {
        String[] labels = {"회복", "골드 획득", "아이템 획득", "보호막 파괴"};
        var kinds = new MvpPaperEffects.Kind[] {MvpPaperEffects.Kind.HEAL, MvpPaperEffects.Kind.GOLD_PICKUP,
                MvpPaperEffects.Kind.ITEM_PICKUP, MvpPaperEffects.Kind.SHIELD_BREAK};
        var gallery = new BufferedImage(960, 608, BufferedImage.TYPE_INT_RGB);
        var g = gallery.createGraphics();
        try {
            g.setColor(new Color(35, 34, 47)); g.fillRect(0, 0, 960, 608);
            g.setFont(sprites.font(16));
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            for (int phase = 1; phase <= 4; phase++) {
                var renderer = new MvpArenaRenderer(sprites);
                renderer.accept(statusWorld(phase - 1), "P1", 0);
                renderer.accept(statusWorld(phase), "P1", 50_000_000L);
                long peak = 50_000_000L + 3 * kinds[phase - 1].frameNanos;
                var actual = render(renderer, statusWorld(phase), peak);
                check(different(actual, render(new MvpArenaRenderer(sprites), statusWorld(phase), peak)),
                        "The actual arena connects status effect " + labels[phase - 1]);
                int x = (phase - 1) % 2 * 480, y = (phase - 1) / 2 * 304;
                g.setColor(new Color(243, 229, 207)); g.drawString(labels[phase - 1], x + 12, y + 18);
                g.drawImage(actual, x, y + 24, 480, 280, null);
            }
        } finally { g.dispose(); }
        ImageIO.write(gallery, "png", output.resolve("status-effects-arena.png").toFile());
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        try (var stream = ImageIO.createImageOutputStream(output.resolve("status-effects-preview.gif").toFile())) {
            writer.setOutput(stream); writer.prepareWriteSequence(null);
            var renderer = new MvpArenaRenderer(sprites);
            renderer.accept(statusWorld(0), "P1", 0);
            for (int frame = 0; frame < 128; frame++) {
                int phase = Math.min(4, frame / 24);
                long now = frame * 40_000_000L;
                if (phase > 0 && frame % 24 == 0) { renderer.accept(statusWorld(phase), "P1", now); }
                var image = render(renderer, statusWorld(phase), now);
                var overlay = image.createGraphics();
                try {
                    overlay.setColor(new Color(35, 34, 47)); overlay.fillRect(0, 0, 720, 34);
                    overlay.setColor(new Color(243, 229, 207)); overlay.setFont(sprites.font(18));
                    overlay.drawString(phase == 0 ? "회복 · 획득 · 보호막 이펙트" : labels[phase - 1], 18, 24);
                } finally { overlay.dispose(); }
                writeGifFrame(writer, image, 4, frame == 0);
            }
            writer.endWriteSequence();
        } finally { writer.dispose(); }
    }

    private static int redPixels(BufferedImage image) {
        int count = 0;
        for (int y = 0; y < image.getHeight(); y++) { for (int x = 0; x < image.getWidth(); x++) {
            int pixel = image.getRGB(x, y), r = pixel >>> 16 & 255, g = pixel >>> 8 & 255, b = pixel & 255;
            if ((pixel >>> 24) >= 128 && r > 80 && r > g * 1.45 && r > b * 1.3) { count++; }
        } }
        return count;
    }

    private static int alphaSum(BufferedImage image) {
        int total = 0;
        for (int y = 0; y < image.getHeight(); y++) { for (int x = 0; x < image.getWidth(); x++) {
            total += image.getRGB(x, y) >>> 24;
        } }
        return total;
    }

    private static void painting(MvpPaperArt art) {
        var image = new BufferedImage(160, 160, BufferedImage.TYPE_INT_ARGB);
        var land = new MvpPaperEffects.Mark(MvpPaperEffects.Kind.LAND, 80, 80, 0, 0);
        var release = new MvpPaperEffects.Mark(MvpPaperEffects.Kind.RELEASE, 40, 40, Math.PI / 2, 0);
        var g = image.createGraphics();
        try {
            art.paint(g, List.of(land), 0, false);
            check(opaque(image) == 0, "Falling paper is reserved for the floor layer");
            art.paint(g, List.of(land), 0, true);
            check(opaque(image) > 0, "The floor layer paints falling paper");
            int before = opaque(image);
            art.paint(g, List.of(release), 0, true);
            check(opaque(image) > before, "Directional release is visible behind the arms and projectile");
        } finally { g.dispose(); }
        var absent = new MvpPaperArt(path -> null);
        check(absent.frame(MvpPaperEffects.Kind.HIT, 0) == null, "Missing optional art is safe");
    }

    private static void actualRenderer(MvpSprites sprites, Path output) throws Exception {
        var renderer = new MvpArenaRenderer(sprites);
        var player = new GameSnapshot.Player("P1", 100, 100, 6, 6);
        var before = new GameSnapshot(0, GameSnapshot.Phase.RUNNING, 1, List.of(player), List.of(), List.of());
        var fired = new GameSnapshot(1, GameSnapshot.Phase.RUNNING, 1, List.of(player), List.of(),
                List.of(new GameSnapshot.Bullet("B1", "P1", 136, 114)));
        renderer.accept(before, "P1", 0);
        renderer.accept(fired, "P1", 50_000_000L);
        var early = render(renderer, fired, 90_000_000L);
        var later = render(renderer, fired, 250_000_000L);
        check(different(early, later), "The arena displays the new release animation");
        ImageIO.write(early, "png", output.resolve("paper-release-arena.png").toFile());
        renderer.accept(new GameSnapshot(2, GameSnapshot.Phase.RUNNING, 1, List.of(player), List.of(), List.of()), "P1", 100_000_000L);
        ImageIO.write(render(renderer, before, 200_000_000L), "png", output.resolve("paper-land-arena.png").toFile());
        renderer.reset();
        var clean = render(renderer, before, 200_000_000L);
        check(!different(clean, render(new MvpArenaRenderer(sprites), before, 200_000_000L)), "Arena reset removes all old paper effects");
    }

    static BufferedImage render(MvpArenaRenderer renderer, GameSnapshot world, long now) {
        var image = new BufferedImage(720, 420, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try { renderer.paint(g, world, "P1", now, null); } finally { g.dispose(); }
        return image;
    }

    private static int opaque(BufferedImage image) {
        int count = 0;
        for (int y = 0; y < image.getHeight(); y++) { for (int x = 0; x < image.getWidth(); x++) {
            if ((image.getRGB(x, y) >>> 24) != 0) { count++; }
        } }
        return count;
    }
    private static boolean different(BufferedImage a, BufferedImage b) {
        for (int y = 0; y < a.getHeight(); y++) { for (int x = 0; x < a.getWidth(); x++) {
            if (a.getRGB(x, y) != b.getRGB(x, y)) { return true; }
        } }
        return false;
    }
    private static void check(boolean condition, String reason) { if (!condition) { throw new AssertionError(reason); } }
}
