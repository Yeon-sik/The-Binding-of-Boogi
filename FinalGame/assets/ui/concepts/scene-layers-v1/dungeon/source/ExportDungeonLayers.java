import java.awt.Polygon;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Rebuild the runtime PNGs from the original menu scene and its restored background. */
final class ExportDungeonLayers {
    private static final int WIDTH = 558;
    private static final int HEIGHT = 314;

    // Hard pixel silhouettes in the original scene coordinates. The character includes its floor shadow.
    private static final Polygon BOOGI = outline(
            420, 126, 441, 126, 442, 129, 449, 129, 450, 132, 454, 134,
            456, 138, 461, 139, 463, 144, 466, 145, 467, 149, 473, 150,
            474, 154, 476, 157, 476, 162, 479, 164, 479, 171, 482, 174,
            482, 192, 479, 196, 479, 202, 476, 205, 475, 209, 470, 212,
            465, 216, 460, 219, 460, 222, 463, 225, 463, 228, 466, 231,
            466, 235, 469, 237, 469, 251, 465, 255, 459, 259, 459, 261,
            469, 261, 469, 263, 478, 264, 482, 266, 482, 269, 476, 271,
            470, 273, 463, 274, 443, 275, 441, 277, 405, 277, 402, 275,
            388, 275, 387, 273, 377, 272, 373, 270, 367, 269, 366, 266,
            366, 264, 371, 262, 378, 262, 378, 260, 391, 260, 391, 258,
            384, 256, 382, 253, 379, 251, 379, 247, 376, 245, 375, 241,
            372, 239, 371, 235, 371, 224, 374, 222, 374, 219, 376, 216,
            378, 213, 383, 211, 388, 209, 385, 207, 383, 205, 383, 202,
            380, 201, 380, 197, 377, 196, 377, 193, 373, 193, 373, 177,
            375, 175, 375, 170, 377, 169, 379, 165, 379, 161, 382, 159,
            385, 156, 385, 153, 388, 150, 390, 148, 392, 145, 395, 144,
            395, 141, 398, 140, 400, 137, 405, 137, 406, 134, 412, 132,
            412, 130, 419, 129);
    private static final Polygon LAMP = outline(
            416, 0, 422, 0, 422, 40, 425, 41, 425, 43, 428, 43, 428, 51,
            430, 54, 430, 57, 432, 59, 432, 66, 429, 68, 428, 71, 431, 73,
            431, 76, 433, 78, 433, 87, 431, 89, 428, 92, 425, 94, 415, 94,
            411, 92, 408, 89, 407, 86, 406, 86, 406, 77, 408, 75, 408, 73,
            410, 71, 412, 70, 412, 67, 409, 67, 409, 60, 411, 58, 411, 54,
            414, 52, 415, 51, 415, 43, 417, 40);
    private static final Polygon BOOK = outline(
            269, 247, 282, 247, 292, 249, 302, 250, 308, 252, 310, 256,
            310, 266, 314, 268, 315, 273, 312, 276, 305, 278, 305, 283,
            302, 286, 297, 287, 292, 294, 286, 297, 269, 297, 262, 296,
            256, 297, 247, 296, 244, 294, 238, 293, 235, 291, 239, 288,
            240, 280, 242, 275, 245, 272, 249, 268, 254, 264, 259, 259,
            262, 254, 266, 252);
    private static final Polygon PAPER = outline(
            324, 272, 329, 272, 334, 275, 338, 276, 341, 276, 347, 279,
            350, 282, 354, 283, 355, 286, 352, 290, 351, 294, 355, 297,
            351, 299, 338, 301, 329, 302, 324, 301, 318, 299, 311, 298,
            306, 296, 310, 293, 312, 288, 316, 285, 319, 282, 321, 277);

    private ExportDungeonLayers() { }

    public static void main(String[] args) throws IOException {
        if (args.length < 1 || args.length > 2) {
            throw new IllegalArgumentException("Expected the scene-layers-v1 folder and optional restored source image");
        }
        Path scene = Path.of(args[0]);
        Path dungeon = scene.resolve("dungeon");
        Path repairPath = dungeon.resolve("source/ambient-repair.png");
        if (args.length == 2) {
            Files.createDirectories(repairPath.getParent());
            save(fit(read(Path.of(args[1]))), repairPath);
        }

        BufferedImage original = readScene(dungeon.resolve("source/lit-reference.png"));
        BufferedImage repair = readScene(repairPath);
        BufferedImage background = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        BufferedImage boogi = transparent();
        BufferedImage boogiLight = transparent();
        BufferedImage lamp = transparent();
        BufferedImage lampLight = transparent();
        BufferedImage light = transparent();
        BufferedImage foreground = transparent();

        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                int lit = original.getRGB(x, y);
                int restored = repair.getRGB(x, y);
                double pixelX = x + 0.5;
                double pixelY = y + 0.5;
                boolean character = BOOGI.contains(pixelX, pixelY)
                        && (y < 260 || x >= 398 && x < 455 && y < 269 || channel(lit, 16) < 75);
                boolean fixture = LAMP.contains(pixelX, pixelY);
                boolean prop = BOOK.contains(pixelX, pixelY) || PAPER.contains(pixelX, pixelY);
                if (character || fixture || prop) {
                    background.setRGB(x, y, restored);
                    light.setRGB(x, y, lightOverlay(restored, hiddenLight(restored, pixelX, pixelY)));
                } else {
                    int unlit = ambient(lit, restored, pixelX, pixelY);
                    background.setRGB(x, y, unlit);
                    light.setRGB(x, y, lightOverlay(unlit, lit));
                }

                if (character) {
                    int unlit = scaleRgb(lit, 0.66, 0.72, 0.86);
                    boogi.setRGB(x, y, unlit);
                    boogiLight.setRGB(x, y, lightOverlay(unlit, lit));
                } else if (fixture) {
                    int unlit = y >= 66 ? scaleRgb(lit, 0.40, 0.47, 0.55) : lit;
                    lamp.setRGB(x, y, unlit);
                    lampLight.setRGB(x, y, lightOverlay(unlit, lit));
                } else if (prop) {
                    foreground.setRGB(x, y, lit);
                }
            }
        }

        save(background, dungeon.resolve("background.png"));
        save(boogi, dungeon.resolve("boogi.png"));
        save(boogiLight, dungeon.resolve("boogi-light.png"));
        save(lamp, dungeon.resolve("lamp.png"));
        save(lampLight, dungeon.resolve("lamp-light.png"));
        save(light, dungeon.resolve("light.png"));
        save(foreground, dungeon.resolve("foreground.png"));
    }

    private static Polygon outline(int... points) {
        Polygon polygon = new Polygon();
        for (int i = 0; i < points.length; i += 2) { polygon.addPoint(points[i], points[i + 1]); }
        return polygon;
    }

    private static BufferedImage transparent() {
        return new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
    }

    private static BufferedImage read(Path path) throws IOException {
        BufferedImage image = ImageIO.read(path.toFile());
        if (image == null) { throw new IOException("Cannot read " + path); }
        return image;
    }

    private static BufferedImage readScene(Path path) throws IOException {
        BufferedImage image = read(path);
        if (image.getWidth() != WIDTH || image.getHeight() != HEIGHT) {
            throw new IOException("Expected a " + WIDTH + "x" + HEIGHT + " scene: " + path);
        }
        return image;
    }

    private static BufferedImage fit(BufferedImage source) {
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < HEIGHT; y++) {
            int sy = (int) ((y + 0.5) * source.getHeight() / HEIGHT);
            for (int x = 0; x < WIDTH; x++) {
                int sx = (int) ((x + 0.5) * source.getWidth() / WIDTH);
                image.setRGB(x, y, source.getRGB(sx, sy));
            }
        }
        return image;
    }

    private static void save(BufferedImage image, Path path) throws IOException {
        if (!ImageIO.write(image, "png", path.toFile())) { throw new IOException("No PNG writer for " + path); }
    }

    private static int ambient(int lit, int restored, double x, double y) {
        double wall = repairBox(x, y, 376, 41, 467, 133, 17);
        double behindCharacter = repairBox(x, y, 367, 119, 483, 275, 12);
        double floor = repairBox(x, y, 337, 242, 513, 296, 17);
        double aroundProps = repairBox(x, y, 238, 244, 359, 303, 8);
        double blend = Math.max(Math.max(wall, behindCharacter), Math.max(floor, aroundProps));
        return rgb(mix(channel(lit, 16), channel(restored, 16), blend),
                mix(channel(lit, 8), channel(restored, 8), blend),
                mix(channel(lit, 0), channel(restored, 0), blend));
    }

    private static double repairBox(double x, double y, int left, int top, int right, int bottom, int edge) {
        double dx = Math.max(0, Math.max(left - x, x - right));
        double dy = Math.max(0, Math.max(top - y, y - bottom));
        double fade = Math.clamp(1.0 - Math.hypot(dx, dy) / edge, 0.0, 1.0);
        return fade * fade * (3.0 - 2.0 * fade);
    }

    // Continue the wall and floor lighting behind the extracted sprites without painting their silhouettes.
    private static int hiddenLight(int unlit, double x, double y) {
        double wall = 1.0 - Math.hypot((x - 420) / 63.0, (y - 88) / 82.0);
        double floor = 1.0 - Math.hypot((x - 420) / 114.0, (y - 264) / 37.0);
        double amount = Math.max(0.0, Math.max(wall, floor)) * 0.90;
        return rgb(mix(channel(unlit, 16), 221, amount),
                mix(channel(unlit, 8), 153, amount),
                mix(channel(unlit, 0), 105, amount));
    }

    private static int mix(int from, int to, double amount) {
        return (int) Math.round(from + (to - from) * amount);
    }

    private static int scaleRgb(int pixel, double red, double green, double blue) {
        return rgb((int) Math.round(channel(pixel, 16) * red),
                (int) Math.round(channel(pixel, 8) * green),
                (int) Math.round(channel(pixel, 0) * blue));
    }

    private static int lightOverlay(int under, int lit) {
        if (under == lit) { return 0; }
        // Invert source-over so full illumination recomposes the original colors.
        int minimum = Math.max(minimumAlpha(channel(under, 16), channel(lit, 16)),
                Math.max(minimumAlpha(channel(under, 8), channel(lit, 8)),
                        minimumAlpha(channel(under, 0), channel(lit, 0))));
        int alpha = Math.min(255, Math.max(32, minimum + 16));
        return (alpha << 24)
                | (overlayChannel(channel(under, 16), channel(lit, 16), alpha) << 16)
                | (overlayChannel(channel(under, 8), channel(lit, 8), alpha) << 8)
                | overlayChannel(channel(under, 0), channel(lit, 0), alpha);
    }

    private static int minimumAlpha(int under, int lit) {
        if (under == lit) { return 0; }
        int range = lit > under ? 255 - under : under;
        return (Math.abs(lit - under) * 255 + range - 1) / range;
    }

    private static int overlayChannel(int under, int lit, int alpha) {
        int kept = (under * (255 - alpha) + 127) / 255;
        return Math.clamp(((lit - kept) * 255 + alpha / 2) / alpha, 0, 255);
    }

    private static int channel(int pixel, int shift) {
        return (pixel >>> shift) & 255;
    }

    private static int rgb(int red, int green, int blue) {
        return 0xff000000 | (red << 16) | (green << 8) | blue;
    }
}
