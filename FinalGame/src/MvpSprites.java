import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;

/** 소스 또는 패키지에 포함된 게임 에셋을 읽는다. */
final class MvpSprites {
    private final Map<String, BufferedImage> images = new HashMap<>();
    private final Font font;
    private final MvpBoogiSprites playerSprites;

    MvpSprites() {
        Path assets = Path.of(System.getProperty("mvp.assets",
                Files.isDirectory(Path.of("FinalGame/assets")) ? "FinalGame/assets" : "assets"));
        String monsters = "sprites/pixel-grid-v2/friends-monsters-v1/";
        MvpBoogiSprites composed;
        try { composed = new MvpBoogiSprites(); }
        catch (IOException ignored) { composed = null; }
        playerSprites = composed;
        for (String direction : new String[] {"down", "left", "right", "up"}) {
            for (int i = 0; i < 4; i++) {
                String assetDirection = direction.equals("down") ? "front" : direction;
                load("cat-" + direction + i, assets, monsters + "hansung-nyang-walk-v1/"
                        + assetDirection + "-" + i + ".png");
                load("chicken-" + direction + i, assets, monsters + "white-chicken-walk-v2/"
                        + assetDirection + "-" + i + ".png");
                load("sangchi-" + direction + i, assets, monsters + "sangchi-run-v5/run-"
                        + assetDirection + "-" + i + ".png");
            }
        }
        font = loadFont(assets);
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

    private void load(String key, Path assets, String relativePath) {
        try (InputStream stream = openAsset(assets, relativePath)) {
            if (stream != null) {
                BufferedImage image = ImageIO.read(stream);
                if (image != null) { images.put(key, image); }
            }
        } catch (IOException ignored) { /* 기본 도형으로도 화면과 조작을 확인할 수 있다. */ }
    }

    private static Font loadFont(Path assets) {
        try (InputStream stream = openAsset(assets, "fonts/galmuri/Galmuri11-Bold.ttf")) {
            if (stream != null) { return Font.createFont(Font.TRUETYPE_FONT, stream); }
        } catch (IOException | FontFormatException ignored) { /* 시스템 글꼴로 표시한다. */ }
        return new Font("Malgun Gothic", Font.PLAIN, 12);
    }

    private static InputStream openAsset(Path assets, String relativePath) throws IOException {
        Path file = assets.resolve(relativePath);
        if (Files.isRegularFile(file)) { return Files.newInputStream(file); }
        return MvpSprites.class.getResourceAsStream("/assets/" + relativePath);
    }
}
