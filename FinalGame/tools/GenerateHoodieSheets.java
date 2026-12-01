import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/** Packs the original player layers and applies the existing cloth palette to a separate sheet. */
public final class GenerateHoodieSheets {
    private static final int FRAME = 64;
    private static final int COLUMNS = 10;
    private static final List<String> DIRECTIONS = List.of("down", "left", "right", "up");

    private GenerateHoodieSheets() { }

    public static void main(String[] args) throws IOException {
        Path sprites = Path.of("FinalGame/assets/sprites/pixel-grid-v2");
        Path costumes = sprites.resolve("costumes");
        int width = FRAME * COLUMNS;
        int height = FRAME * DIRECTIONS.size();
        BufferedImage mask = read(costumes.resolve("hoodie-mask.png"), width, height);
        var basic = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var mint = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var basicWood = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var mintWood = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int row = 0; row < DIRECTIONS.size(); row++) {
            List<String> layers = layers(DIRECTIONS.get(row));
            for (int column = 0; column < layers.size(); column++) {
                BufferedImage layer = read(sprites.resolve(layers.get(column)), FRAME, FRAME);
                for (int y = 0; y < FRAME; y++) {
                    for (int x = 0; x < FRAME; x++) {
                        int sheetX = column * FRAME + x;
                        int sheetY = row * FRAME + y;
                        int color = layer.getRGB(x, y);
                        basic.setRGB(sheetX, sheetY, color);
                        boolean cloth = (mask.getRGB(sheetX, sheetY) >>> 24) != 0;
                        int mintColor = cloth ? mint(color) : color;
                        boolean shell = column <= 5 && !cloth && shellPixel(row, x, y);
                        mint.setRGB(sheetX, sheetY, mintColor);
                        basicWood.setRGB(sheetX, sheetY, shell ? wood(color) : color);
                        mintWood.setRGB(sheetX, sheetY, shell ? wood(color) : mintColor);
                    }
                }
            }
        }
        ImageIO.write(basic, "png", costumes.resolve("hoodie-basic.png").toFile());
        ImageIO.write(mint, "png", costumes.resolve("hoodie-mint.png").toFile());
        ImageIO.write(basicWood, "png", costumes.resolve("hoodie-basic-wood.png").toFile());
        ImageIO.write(mintWood, "png", costumes.resolve("hoodie-mint-wood.png").toFile());
    }

    private static List<String> layers(String direction) {
        var layers = new ArrayList<String>();
        layers.add("movement/idle-" + direction + ".png");
        for (int frame = 0; frame < 4; frame++) { layers.add("movement/" + direction + "-" + frame + ".png"); }
        layers.add("attack-v1/bodies/" + direction + ".png");
        for (String phase : List.of("drop-start", "drop-mid", "drop-end", "idle")) {
            layers.add("attack-v1/arms-front/" + direction + "-" + phase + ".png");
        }
        return layers;
    }

    private static int mint(int color) {
        return switch (color) {
            case 0xff273152 -> 0xff25594f;
            case 0xff404d76 -> 0xff448c78;
            case 0xff7796c1 -> 0xff75bea2;
            case 0xffa7bbd7 -> 0xffa9e2c7;
            default -> color;
        };
    }

    private static boolean shellPixel(int direction, int x, int y) {
        if (y < 37 || y > 55) { return false; }
        return switch (direction) {
            case 0 -> x >= 9 && x <= 25;
            case 1 -> x >= 36 && x <= 53;
            case 2 -> x >= 9 && x <= 27;
            case 3 -> x >= 15 && x <= 49;
            default -> false;
        };
    }

    private static int wood(int color) {
        return switch (color) {
            case 0xff273152 -> 0xff523328;
            case 0xff404d76 -> 0xff89533a;
            case 0xff7796c1 -> 0xffbb8054;
            case 0xffa7bbd7 -> 0xffe0b27a;
            default -> color;
        };
    }

    private static BufferedImage read(Path path, int width, int height) throws IOException {
        BufferedImage image = ImageIO.read(path.toFile());
        if (image == null || image.getWidth() != width || image.getHeight() != height) {
            throw new IOException("Unexpected sprite dimensions: " + path);
        }
        return image;
    }
}
