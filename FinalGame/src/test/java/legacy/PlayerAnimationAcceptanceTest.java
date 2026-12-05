import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;

public final class PlayerAnimationAcceptanceTest {
    private static final String SYMBOLS = "KNSHBFfbrRgmoc";
    private static final int[] RGB = {0x0a0f1e, 0x273152, 0x404d76, 0x7796c1, 0xa7bbd7, 0xffedd8,
            0xdcc1ab, 0xaf8b77, 0xa53c51, 0x6f2a3e, 0x8b8996, 0x545265, 0x7f865c, 0x35272f};
    private PlayerAnimationAcceptanceTest() { }
    private static long ms(long value) { return value * 1_000_000L; }
    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]); Files.createDirectories(output);
        Path sprites = Path.of(args[1]);
        clocks(); remote();
        check(BoogiSprites.class.getResource("/assets/sprites/pixel-grid-v2/movement/idle-down.png") != null,
                "Runtime assets must be on the classpath, including inside the packaged JAR");
        var set = new BoogiSprites();
        projectiles(set, sprites, output);
        int combinations = 0;
        for (var direction : PlayerAnimation.Facing.values()) {
            for (int walk = -1; walk < 4; walk++) {
                BufferedImage motion = set.frame(new PlayerAnimation.Pose(direction, walk, -1));
                checkPixels(motion, output, direction.asset() + "-walk-" + walk);
                for (int attack = 0; attack < 4; attack++) {
                    BufferedImage composed = set.frame(new PlayerAnimation.Pose(direction, walk, attack));
                    String name = direction.asset() + "-walk-" + walk + "-attack-" + attack;
                    checkPixels(composed, output, name);
                    for (int y = 0; y < 37 + (walk < 0 ? 0 : walk % 2); y++) {
                        for (int x = 0; x < 64; x++) {
                            if ((motion.getRGB(x, y) >>> 24) != 0) { check(composed.getRGB(x, y) == motion.getRGB(x, y), name + " shared hood contour"); }
                        }
                    }
                    for (int y = 57; y < 64; y++) {
                        for (int x = 0; x < 64; x++) { check(composed.getRGB(x, y) == motion.getRGB(x, y), name + " moving feet"); }
                    }
                    combinations++;
                }
            }
            BufferedImage a = set.frame(new PlayerAnimation.Pose(direction, 0, 1));
            BufferedImage b = set.frame(new PlayerAnimation.Pose(direction, 2, 1));
            boolean feetChanged = false;
            for (int y = 54; y < 64; y++) {
                for (int x = 0; x < 64; x++) { feetChanged |= a.getRGB(x, y) != b.getRGB(x, y); }
            }
            check(feetChanged, direction + ": the same attack phase must support different gait phases");
        }
        previews(set, sprites, output);
        if (args.length > 2 && args[2].equals("--write-assets")) { writeMovement(set, sprites); }
        Files.writeString(output.resolve("player-animation-result.txt"),
                "PASS: independent clocks, stop/restart, remote shot dedup/reset, " + combinations
                + " attack/gait compositions, native palette/alpha/connectivity, shared hood and moving feet.\n");
        System.out.println("ALL PLAYER ANIMATION TESTS PASSED: " + combinations + " attack/gait compositions; ARTIFACTS=" + output);
    }

    private static void clocks() {
        var animation = new PlayerAnimation();
        animation.movement(1, 0, 0); animation.attack(PlayerAnimation.Facing.UP, ms(30));
        check(animation.pose(ms(120)).walkFrame() == 1, "Attack cannot stop the gait");
        check(animation.pose(ms(240)).walkFrame() == 2, "Gait continues through recovery");
        check(animation.pose(ms(310)).attackFrame() == -1 && animation.pose(ms(310)).walkFrame() == 2, "Attack completion cannot rewind gait");
        animation.attack(PlayerAnimation.Facing.LEFT, ms(350));
        check(animation.pose(ms(360)).walkFrame() == 3, "Repeated shot cannot restart gait");
        animation.movement(0, 0, ms(380));
        check(animation.pose(ms(430)).walkFrame() == -1 && animation.pose(ms(430)).attackFrame() == 1, "Stopping feet cannot cancel attack");
        animation.movement(0, -1, ms(440));
        check(animation.pose(ms(440)).walkFrame() == 0 && animation.pose(ms(440)).attackFrame() == 1, "Movement starts during an existing attack");
        animation.aim(PlayerAnimation.Facing.DOWN);
        check(animation.pose(ms(650)).facing() == PlayerAnimation.Facing.DOWN, "Held aim persists between shots");
        animation.aim(null);
        animation.movement(0, -1, ms(660));
        check(animation.pose(ms(660)).facing() == PlayerAnimation.Facing.DOWN, "Release keeps the attack direction during unchanged movement");
        animation.movement(0, 0, ms(670));
        animation.movement(0, -1, ms(680));
        check(animation.pose(ms(680)).facing() == PlayerAnimation.Facing.UP, "Starting to move again turns the player");
        System.out.println("[PASS] independent clocks, repeated attacks, stop/start mid-attack and held aim");
    }

    private static WorldSnapshot world(String epoch, List<WorldSnapshot.Bullet> bullets) {
        return new WorldSnapshot(epoch, 1, "RUNNING", 1, 3000, 0, "0".repeat(64),
                List.of(new WorldSnapshot.Player("P1", 100, 100, 100, true, true, 0, 0, 0),
                        new WorldSnapshot.Player("P2", 200, 100, 100, true, true, 0, 0, 0)),
                List.of(), bullets, List.of());
    }

    private static void remote() {
        var renderer = new PlayerSpriteRenderer();
        var initial = world("a".repeat(32), List.of());
        renderer.accept(initial, "P1", 0);
        var shot = world(initial.epoch(), List.of(new WorldSnapshot.Bullet("B1", 250, 114, "P2")));
        renderer.accept(shot, "P1", ms(10));
        var other = shot.players().get(1);
        check(renderer.pose(other, "P1", "RUNNING", ms(20)).attackFrame() == 0, "Remote shot starts animation");
        renderer.accept(shot, "P1", ms(70));
        check(renderer.pose(other, "P1", "RUNNING", ms(90)).attackFrame() == 1, "Repeated WORLD cannot restart the same shot");
        var recovered = renderer.pose(other, "P1", "RUNNING", ms(300));
        check(recovered.attackFrame() == -1 && recovered.facing() == PlayerAnimation.Facing.RIGHT,
                "The teammate keeps facing the last shot after the animation ends");
        renderer.accept(world("b".repeat(32), shot.bullets()), "P1", ms(310));
        check(renderer.pose(other, "P1", "RUNNING", ms(310)).attackFrame() == -1, "New round discards old attack state");
        renderer.direction(1, 0); renderer.attack("P1", PlayerAnimation.Facing.UP, ms(320));
        check(renderer.pose(initial.players().getFirst(), "P1", "RUNNING", ms(330)).walkFrame() == 0, "Local movement and attack render together");
        renderer.reset();
        check(renderer.pose(initial.players().getFirst(), "P1", "RUNNING", ms(340)).attackFrame() == -1, "Disconnect resets animation");
        System.out.println("[PASS] remote shot deduplication, round/disconnect resets and local composition");
    }

    private static void checkPixels(BufferedImage image, Path output, String name) throws IOException {
        Set<Integer> palette = new HashSet<>(); for (int rgb : RGB) { palette.add(0xff000000 | rgb); }
        int opaque = 0, start = -1;
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                int c = image.getRGB(x, y);
                check((c >>> 24) == 0 || (c >>> 24) == 255, name + " fractional alpha");
                if ((c >>> 24) != 0) { check(palette.contains(c), name + " palette"); opaque++; start = y * 64 + x; }
            }
        }
        var seen = new boolean[4096]; var queue = new ArrayDeque<Integer>(); queue.add(start); seen[start] = true;
        int visited = 0;
        while (!queue.isEmpty()) {
            int p = queue.removeFirst(); visited++;
            for (int n : new int[] {p - 1, p + 1, p - 64, p + 64}) {
                if (n < 0 || n >= 4096 || Math.abs(n % 64 - p % 64) + Math.abs(n / 64 - p / 64) != 1 || seen[n]) { continue; }
                if ((image.getRGB(n % 64, n / 64) >>> 24) != 0) { seen[n] = true; queue.add(n); }
            }
        }
        if (visited != opaque) { ImageIO.write(image, "png", output.resolve(name + "-detached.png").toFile()); }
        check(visited == opaque, name + ": detached pixels " + (opaque - visited));
    }

    private static void projectiles(BoogiSprites set, Path sprites, Path output) throws IOException {
        check(BoogiSprites.class.getResource("/assets/sprites/pixel-grid-v2/attack-v1/paper-ball-sheet.png") != null,
                "Paper sheet must be bundled in the runtime classpath");
        Set<Integer> palette = new HashSet<>(); for (int rgb : RGB) { palette.add(0xff000000 | rgb); }
        int area = -1;
        for (int phase = 0; phase < 4; phase++) {
            BufferedImage image = set.projectileFrame(ms(phase * 80L));
            BufferedImage nativeFile = ImageIO.read(sprites.resolve("attack-v1/paper-ball-" + phase + ".png").toFile());
            check(image.getWidth() == 16 && image.getHeight() == 16, "Native16x16 paper");
            int opaque = 0;
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int color = image.getRGB(x, y);
                    check(color == nativeFile.getRGB(x, y), "Paper sheet/source mismatch");
                    check((color >>> 24) == 0 || (color >>> 24) == 255, "Paper alpha");
                    if ((color >>> 24) != 0) { check(palette.contains(color), "Paper palette"); opaque++; }
                    check(set.projectileFrame(ms((phase + 1L) * 80)).getRGB(15 - y, x) == color,
                            "Paper turns on the native grid without changing pixel size");
                }
            }
            if (area < 0) { area = opaque; }
            check(area == opaque && area > 100, "Consistent larger paper size");
        }
        check(set.projectileFrame(ms(320)) == set.projectileFrame(0), "Paper loops after320ms");
        var renderer = new PlayerSpriteRenderer();
        var snapshot = world("d".repeat(32), List.of(new WorldSnapshot.Bullet("B1", 300, 200, "P1")));
        renderer.accept(snapshot, "P1", 0); renderer.accept(snapshot, "P1", ms(100));
        BufferedImage board = canvas(GameProtocol.WIDTH, GameProtocol.HEIGHT);
        Graphics2D g = board.createGraphics(); ArenaRenderer.paint(g, snapshot, "P1", renderer, ms(160)); g.dispose();
        BufferedImage expected = set.projectileFrame(ms(160));
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                if ((expected.getRGB(x, y) >>> 24) != 0) {
                    check(board.getRGB(292 + x, 192 + y) == expected.getRGB(x, y), "Game renders rotating paper at the authoritative bullet centre");
                }
            }
        }
        ImageIO.write(board, "png", output.resolve("paper-runtime-preview.png").toFile());
        System.out.println("[PASS] native16px paper, exact quarter turns,320ms loop, stable birth time and arena rendering");
    }

    private static BufferedImage canvas(int width, int height) {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics(); g.setColor(new Color(24, 28, 43)); g.fillRect(0, 0, width, height); g.dispose();
        return image;
    }

    private static void draw(BufferedImage target, BufferedImage sprite, int x, int y, int scale) {
        Graphics2D g = target.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(sprite, x, y, 64 * scale, 64 * scale, null); g.dispose();
    }

    private static void previews(BoogiSprites set, Path sprites, Path output) throws IOException {
        BufferedImage comparison = canvas(648, 864);
        BufferedImage beforeSheet = ImageIO.read(sprites.resolve("attack-v1/source/movement-outline-before.png").toFile());
        for (var direction : PlayerAnimation.Facing.values()) {
            int y = direction.ordinal() * 216;
            draw(comparison, beforeSheet.getSubimage(0, direction.ordinal() * 64, 64, 64), 12, y + 12, 3);
            draw(comparison, set.frame(new PlayerAnimation.Pose(direction, 0, -1)), 228, y + 12, 3);
            draw(comparison, set.frame(new PlayerAnimation.Pose(direction, 0, 1)), 444, y + 12, 3);
        }
        ImageIO.write(comparison, "png", output.resolve("movement-attack-comparison.png").toFile());
        var renderer = new PlayerSpriteRenderer();
        WorldSnapshot world = world("c".repeat(32), List.of());
        renderer.accept(world, "P1", 0); renderer.direction(1, 0); renderer.aim(PlayerAnimation.Facing.RIGHT);
        renderer.attack("P1", PlayerAnimation.Facing.RIGHT, 0);
        renderer.pose(world.players().getFirst(), "P1", "RUNNING", 0);
        BufferedImage board = canvas(GameProtocol.WIDTH, GameProtocol.HEIGHT);
        Graphics2D graphics = board.createGraphics();
        ArenaRenderer.paint(graphics, world, "P1", renderer, ms(160)); graphics.dispose();
        BufferedImage expected = set.frame(renderer.pose(world.players().getFirst(), "P1", "RUNNING", ms(160)));
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                if ((expected.getRGB(x, y) >>> 24) != 0) {
                    check(board.getRGB(82 + x, 68 + y) == expected.getRGB(x, y), "Actual arena uses the shared compositor");
                }
            }
        }
        ImageIO.write(board, "png", output.resolve("runtime-preview.png").toFile());
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(output.resolve("move-attack-preview.gif").toFile())) {
            writer.setOutput(stream); writer.prepareWriteSequence(null);
            var animations = new PlayerAnimation[4];
            for (var direction : PlayerAnimation.Facing.values()) {
                int d = direction.ordinal(); animations[d] = new PlayerAnimation();
                animations[d].movement(d == 1 ? -1 : d == 2 ? 1 : 0, d == 0 ? 1 : d == 3 ? -1 : 0, 0);
                animations[d].aim(direction);
            }
            for (int f = 0; f < 60; f++) {
                BufferedImage frame = canvas(576, 576);
                for (var direction : PlayerAnimation.Facing.values()) {
                    int d = direction.ordinal(); long now = ms(f * 40L);
                    if (f % 10 == 0) { animations[d].attack(direction, now); }
                    draw(frame, set.frame(animations[d].pose(now)), 16 + d % 2 * 288, 16 + d / 2 * 288, 4);
                }
                var metadata = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(frame), writer.getDefaultWriteParam());
                String format = metadata.getNativeMetadataFormatName();
                var root = (IIOMetadataNode) metadata.getAsTree(format);
                var control = (IIOMetadataNode) root.getElementsByTagName("GraphicControlExtension").item(0);
                control.setAttribute("delayTime", "4"); control.setAttribute("disposalMethod", "none");
                control.setAttribute("transparentColorFlag", "FALSE");
                if (f == 0) {
                    var extensions = new IIOMetadataNode("ApplicationExtensions"); var loop = new IIOMetadataNode("ApplicationExtension");
                    loop.setAttribute("applicationID", "NETSCAPE"); loop.setAttribute("authenticationCode", "2.0");
                    loop.setUserObject(new byte[] {1, 0, 0}); extensions.appendChild(loop); root.appendChild(extensions);
                }
                metadata.setFromTree(format, root);
                writer.writeToSequence(new javax.imageio.IIOImage(frame, null, metadata), writer.getDefaultWriteParam());
            }
            writer.endWriteSequence();
        } finally { writer.dispose(); }
    }

    private static void writeMovement(BoogiSprites set, Path sprites) throws IOException {
        for (var direction : PlayerAnimation.Facing.values()) {
            for (int w = 0; w < 4; w++) {
                BufferedImage image = set.frame(new PlayerAnimation.Pose(direction, w, -1));
                ImageIO.write(image, "png", sprites.resolve("movement/" + direction.asset() + "-" + w + ".png").toFile());
                var rows = new java.util.ArrayList<String>();
                for (int y = 0; y < 64; y++) {
                    var row = new StringBuilder();
                    for (int x = 0; x < 64; x++) {
                        int color = image.getRGB(x, y), index = -1;
                        if ((color >>> 24) != 0) { for (int i = 0; i < RGB.length; i++) { if ((0xff000000 | RGB[i]) == color) { index = i; break; } } }
                        row.append(index < 0 ? '.' : SYMBOLS.charAt(index));
                    }
                    rows.add(row.toString());
                }
                Files.write(sprites.resolve("source/movement-grids/" + direction.asset() + "-" + w + ".grid.txt"), rows);
            }
        }
    }
}
