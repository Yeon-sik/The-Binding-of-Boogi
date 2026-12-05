import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import javax.imageio.ImageIO;

/** Native 64px composition; shared hood, walking body/feet and independent attack arm. */
public final class BoogiSprites {
    private static final String ROOT = "assets/sprites/pixel-grid-v2/";
    private static final String[] PHASES = {"drop-start", "drop-mid", "drop-end", "idle"};
    // Native bounds of the attacking sleeve; lower feet are protected separately.
    private static final int[][] SLEEVE = {{39, 41, 52, 55}, {30, 37, 45, 53},
            {23, 37, 36, 53}, {12, 37, 25, 52}};
    private final BufferedImage[][] motion = new BufferedImage[4][5];
    private final BufferedImage[][][] attack = new BufferedImage[4][5][4];
    private final BufferedImage[] paper = new BufferedImage[4];

    // 부기의 방향별 걷기와 공격 프레임을 미리 조합한다.
    public BoogiSprites() throws IOException {
        for (var facing : PlayerAnimation.Facing.values()) {
            int d = facing.ordinal();
            String direction = facing.asset();
            BufferedImage idle = read("movement/idle-" + direction + ".png");
            BufferedImage body = read("attack-v1/bodies/" + direction + ".png");
            var arms = new BufferedImage[4];
            for (int a = 0; a < 4; a++) { arms[a] = read("attack-v1/arms-front/" + direction + "-" + PHASES[a] + ".png"); }
            for (int w = -1; w < 4; w++) {
                int index = w + 1, bob = w < 0 ? 0 : w % 2;
                BufferedImage original = w < 0 ? idle : read("movement/" + direction + "-" + w + ".png");
                BufferedImage shared = copy(original);
                // A single approved contour/face per direction, translated by the native gait bob.
                for (int y = 0; y < 37 + bob; y++) {
                    for (int x = 0; x < 64; x++) { shared.setRGB(x, y, y < bob ? 0 : idle.getRGB(x, y - bob)); }
                }
                motion[d][index] = shared;
                BufferedImage unarmed = copy(shared);
                boolean[][] feet = feetMask(shared);
                int[] sleeve = SLEEVE[d];
                for (int y = sleeve[1] + bob; y <= sleeve[3] + bob; y++) {
                    for (int x = sleeve[0]; x <= sleeve[2]; x++) {
                        if (!feet[x][y]) { unarmed.setRGB(x, y, body.getRGB(x, y - bob)); }
                    }
                }
                for (int a = 0; a < 4; a++) {
                    BufferedImage composed = copy(unarmed);
                    over(composed, arms[a], bob);
                    // A raised rear sleeve passes behind the hood, never repaints its contour.
                    for (int y = 0; y < 37 + bob; y++) {
                        for (int x = 0; x < 64; x++) {
                            int hood = shared.getRGB(x, y);
                            if ((hood >>> 24) != 0) { composed.setRGB(x, y, hood); }
                        }
                    }
                    attack[d][index][a] = composed;
                }
            }
        }
        BufferedImage paperSheet = read("attack-v1/paper-ball-sheet.png", 64, 16);
        for (int phase = 0; phase < 4; phase++) { paper[phase] = paperSheet.getSubimage(phase * 16, 0, 16, 16); }
    }

    // 캐릭터의 방향과 자세에 맞는 스프라이트를 반환한다.
    public BufferedImage frame(PlayerAnimation.Pose pose) {
        int d = pose.facing().ordinal(), w = pose.walkFrame() + 1;
        return pose.attackFrame() < 0 ? motion[d][w] : attack[d][w][pose.attackFrame()];
    }

    // 투사체의 생존 시간에 맞는 종이 뭉치 프레임을 반환한다.
    public BufferedImage projectileFrame(long ageNanos) {
        return paper[(int) (Math.max(0, ageNanos) / 80_000_000L % paper.length)];
    }

    // 64×64 스프라이트를 읽는다.
    private static BufferedImage read(String relative) throws IOException {
        return read(relative, 64, 64);
    }

    // 클래스패스나 로컬 에셋 폴더에서 스프라이트를 읽는다.
    private static BufferedImage read(String relative, int width, int height) throws IOException {
        String resource = ROOT + relative;
        try (InputStream stream = BoogiSprites.class.getResourceAsStream("/" + resource)) {
            if (stream != null) { return decode(stream, resource, width, height); }
        }
        // Eclipse/source launches can use the project directory without a resource-copy step.
        for (Path path : new Path[] {Path.of(resource), Path.of("FinalGame").resolve(resource)}) {
            if (Files.isRegularFile(path)) {
                try (InputStream stream = Files.newInputStream(path)) { return decode(stream, resource, width, height); }
            }
        }
        throw new IOException("Missing player sprite: " + resource);
    }

    // 이미지를 디코딩하고 지정한 크기인지 확인한다.
    private static BufferedImage decode(InputStream stream, String name, int width, int height) throws IOException {
        BufferedImage image = ImageIO.read(stream);
        if (image == null || image.getWidth() != width || image.getHeight() != height) {
            throw new IOException("Expected native" + width + "x" + height + " sprite: " + name);
        }
        return image;
    }

    // 원본 스프라이트를 수정할 수 있는 새 이미지로 복사한다.
    private static BufferedImage copy(BufferedImage source) {
        var image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 64, 64, source.getRGB(0, 0, 64, 64, null, 0, 64), 0, 64);
        return image;
    }

    // 레이어의 불투명 픽셀을 상하 오프셋을 적용해 합성한다.
    private static void over(BufferedImage target, BufferedImage layer, int bob) {
        for (int y = 0; y < 64 - bob; y++) {
            for (int x = 0; x < 64; x++) {
                int color = layer.getRGB(x, y);
                if ((color >>> 24) != 0) { target.setRGB(x, y + bob, color); }
            }
        }
    }

    // 색이 부기의 피부 팔레트에 속하는지 확인한다.
    private static boolean skin(int color) { return color == 0xffffedd8 || color == 0xffdcc1ab; }

    // 같은 피부색 영역을 추적해 발 픽셀을 찾는다.
    private static boolean[][] feetMask(BufferedImage image) {
        var seen = new boolean[64][64];
        var feet = new boolean[64][64];
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                if (seen[x][y] || !skin(image.getRGB(x, y))) { continue; }
                var queue = new ArrayDeque<Integer>();
                var component = new ArrayDeque<Integer>();
                queue.add(y * 64 + x); seen[x][y] = true;
                int bottom = y;
                while (!queue.isEmpty()) {
                    int point = queue.removeFirst(), px = point % 64, py = point / 64;
                    component.add(point); bottom = Math.max(bottom, py);
                    for (int next : new int[] {point - 1, point + 1, point - 64, point + 64}) {
                        int nx = next % 64, ny = next / 64;
                        if (next < 0 || next >= 4096 || Math.abs(nx - px) + Math.abs(ny - py) != 1) { continue; }
                        if (!seen[nx][ny] && skin(image.getRGB(nx, ny))) { seen[nx][ny] = true; queue.add(next); }
                    }
                }
                if (bottom < 55) { continue; }
                for (int point : component) {
                    for (int yy = Math.max(0, point / 64 - 2); yy <= Math.min(63, point / 64 + 2); yy++) {
                        for (int xx = Math.max(0, point % 64 - 2); xx <= Math.min(63, point % 64 + 2); xx++) { feet[xx][yy] = true; }
                    }
                }
            }
        }
        return feet;
    }
}
