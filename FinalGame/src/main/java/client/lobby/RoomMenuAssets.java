import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** 시작 타이틀은 나머지 메뉴 그림을 초기화하기 전에도 같은 자원을 읽을 수 있다. */
final class RoomMenuAssets {
    private RoomMenuAssets() { }

    // 클래스패스나 로컬 에셋 폴더에서 입력 스트림을 연다.
    static InputStream open(String relative) throws IOException {
        InputStream stream = RoomMenuAssets.class.getResourceAsStream("/assets/" + relative);
        if (stream != null) { return stream; }
        Path root = Files.isDirectory(Path.of("FinalGame/assets")) ? Path.of("FinalGame/assets") : Path.of("assets");
        Path path = root.resolve(relative);
        return Files.isRegularFile(path) ? Files.newInputStream(path) : null;
    }

    // 에셋 스트림에서 UI 이미지를 읽는다.
    static BufferedImage image(String relative) {
        try (InputStream stream = open(relative)) {
            return stream == null ? null : ImageIO.read(stream);
        } catch (IOException ignored) { return null; }
    }
}
