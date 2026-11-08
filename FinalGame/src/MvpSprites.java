import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;

/** 저장소의 로컬 에셋만 읽는다. 에셋이 없으면 렌더러의 기본 도형을 사용한다. */
final class MvpSprites {
    private final Map<String, BufferedImage> images = new HashMap<>();
    private final Font font;
    private final MvpBoogiSprites playerSprites;

    MvpSprites() {
        Path assets = Path.of(System.getProperty("mvp.assets",
                Files.isDirectory(Path.of("FinalGame/assets")) ? "FinalGame/assets" : "assets"));
        Path sprites = assets.resolve("sprites/pixel-grid-v2");
        MvpBoogiSprites composed;
        try { composed = new MvpBoogiSprites(); }
        catch (IOException ignored) { composed = null; }
        playerSprites = composed;
        for (String direction : new String[] {"down", "left", "right", "up"}) {
            for (int i = 0; i < 4; i++) {
                String assetDirection = direction.equals("down") ? "front" : direction;
                load("cat-" + direction + i, sprites.resolve("friends-monsters-v1/hansung-nyang-walk-v1/"
                        + assetDirection + "-" + i + ".png"));
                load("chicken-" + direction + i, sprites.resolve("friends-monsters-v1/white-chicken-walk-v2/"
                        + assetDirection + "-" + i + ".png"));
                load("sangchi-" + direction + i, sprites.resolve("friends-monsters-v1/sangchi-run-v5/run-"
                        + assetDirection + "-" + i + ".png"));
            }
        }
        font = loadFont(assets.resolve("fonts/galmuri/Galmuri11-Bold.ttf"));
    }

    Font font(float size) { return font.deriveFont(size); }

    BufferedImage player(MvpPlayerAnimation.Pose pose) {
        return playerSprites == null ? null : playerSprites.frame(pose);
    }

    BufferedImage paper(long ageNanos) { return playerSprites == null ? null : playerSprites.projectileFrame(ageNanos); }

    BufferedImage monster(String appearance, String direction, long ageNanos) {
        long frameNanos = switch (appearance) { case "chicken" -> 130_000_000L; case "sangchi" -> 80_000_000L; default -> 160_000_000L; };
        int frame = (int) (Math.max(0, ageNanos) / frameNanos % 4);
        return images.get(appearance + "-" + direction + frame);
    }

    static String appearance(MvpDungeonView dungeon) {
        if (dungeon == null) { return "cat"; }
        return switch (dungeon.currentRoomId()) { case "FIGHT_2" -> "chicken"; case "FIGHT_3" -> "sangchi"; default -> "cat"; };
    }

    private void load(String key, Path path) {
        if (!Files.isRegularFile(path)) { return; }
        try {
            BufferedImage image = ImageIO.read(path.toFile());
            if (image != null) { images.put(key, image); }
        } catch (IOException ignored) { /* 기본 도형으로도 화면과 조작을 확인할 수 있다. */ }
    }

    private static Font loadFont(Path path) {
        try { return Font.createFont(Font.TRUETYPE_FONT, path.toFile()); }
        catch (IOException | FontFormatException ignored) { return new Font("Malgun Gothic", Font.PLAIN, 12); }
    }
}
