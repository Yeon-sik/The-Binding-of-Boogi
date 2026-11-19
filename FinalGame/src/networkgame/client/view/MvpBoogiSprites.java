package networkgame.client.view;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import javax.imageio.ImageIO;

// 협동 게임 화면에서 이동 중에도 공격 팔을 겹쳐 그릴 수 있도록 부기 프레임을 준비한다.
/** BoogiSprites의 승인된 64px 합성을 B 화면으로 옮긴다. 걷는 하체와 공격 팔을 함께 사용한다. */
public final class MvpBoogiSprites {
    private static final String ROOT = "assets/sprites/pixel-grid-v2/";
    private static final String[] PHASES = {"drop-start", "drop-mid", "drop-end", "idle"};
    // Native bounds of the attacking sleeve; lower feet are protected separately.
    private static final int[][] SLEEVE = {{39, 41, 52, 55}, {30, 37, 45, 53},
            {23, 37, 36, 53}, {12, 37, 25, 52}};
    private final BufferedImage[][] motion = new BufferedImage[4][5];
    private final BufferedImage[][][] attack = new BufferedImage[4][5][4];
    private final BufferedImage[] paper = new BufferedImage[4];

    public MvpBoogiSprites() throws IOException {
        for (var facing : MvpPlayerAnimation.Facing.values()) {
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

    public BufferedImage frame(MvpPlayerAnimation.Pose pose) {
        int d = pose.facing().ordinal(), w = pose.walkFrame() + 1;
        return pose.attackFrame() < 0 ? motion[d][w] : attack[d][w][pose.attackFrame()];
    }

    public BufferedImage projectileFrame(long ageNanos) {
        return paper[(int) (Math.max(0, ageNanos) / 80_000_000L % paper.length)];
    }

    private static BufferedImage read(String relative) throws IOException {
        return read(relative, 64, 64);
    }

    private static BufferedImage read(String relative, int width, int height) throws IOException {
        String resource = ROOT + relative;
        String configuredRoot = System.getProperty("mvp.assets");
        if (configuredRoot != null) {
            Path path = Path.of(configuredRoot).resolve("sprites/pixel-grid-v2").resolve(relative);
            try (InputStream stream = Files.newInputStream(path)) { return decode(stream, resource, width, height); }
        }
        try (InputStream stream = MvpBoogiSprites.class.getResourceAsStream("/" + resource)) {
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

    // 이미지를 읽고 합성에 필요한 원본 픽셀 크기와 일치하는지 검사한다.
    private static BufferedImage decode(InputStream stream, String name, int width, int height) throws IOException {
        BufferedImage image = ImageIO.read(stream);
        if (image == null || image.getWidth() != width || image.getHeight() != height) {
            throw new IOException("Expected native" + width + "x" + height + " sprite: " + name);
        }
        return image;
    }

    private static BufferedImage copy(BufferedImage source) {
        var image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 64, 64, source.getRGB(0, 0, 64, 64, null, 0, 64), 0, 64);
        return image;
    }

    private static void over(BufferedImage target, BufferedImage layer, int bob) {
        for (int y = 0; y < 64 - bob; y++) {
            for (int x = 0; x < 64; x++) {
                int color = layer.getRGB(x, y);
                if ((color >>> 24) != 0) { target.setRGB(x, y + bob, color); }
            }
        }
    }

    private static boolean skin(int color) { return color == 0xffffedd8 || color == 0xffdcc1ab; }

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
