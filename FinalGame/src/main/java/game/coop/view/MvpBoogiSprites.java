import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;

/** BoogiSprites의 승인된 64px 합성을 B 화면으로 옮긴다. 걷는 하체와 공격 팔을 함께 사용한다. */
public final class MvpBoogiSprites {
    record IdlePreview(BufferedImage front, BufferedImage rear) { }
    private static final String ROOT = "assets/sprites/pixel-grid-v2/";
    private static final String[] PHASES = {"drop-start", "drop-mid", "drop-end", "idle"};
    // Native bounds of the attacking sleeve; lower feet are protected separately.
    private static final int[][] SLEEVE = {{39, 41, 52, 55}, {30, 37, 45, 53},
            {23, 37, 36, 53}, {12, 37, 25, 52}};
    private final BufferedImage[][] motion = new BufferedImage[4][5];
    private final BufferedImage[][][] attack = new BufferedImage[4][5][4];
    private final BufferedImage[] paper = new BufferedImage[4];
    private final MvpFlinchSprites flinch;

    private int composedFrames;

    // 기본 몸 외형의 부기 프레임을 준비한다.
    public MvpBoogiSprites() throws IOException { this(PlayerOutfit.DEFAULT.body()); }

    // 이 외형을 위해 합성한 프레임 개수를 반환한다.
    int composedFrames() { return composedFrames; }

    // 선택한 후드와 등껍질 색으로 이동 및 공격 스프라이트를 합성한다.
    MvpBoogiSprites(PlayerOutfit.Body style) throws IOException {
        BufferedImage hoodieMask = style.hoodie() == PlayerOutfit.Hoodie.BASIC ? null : read("costumes/hoodie-mask.png", 640, 256);
        BufferedImage shellMask = style.shell() == PlayerOutfit.Shell.BASIC ? null : read("costumes/shell-mask.png", 640, 256);
        for (var facing : MvpPlayerAnimation.Facing.values()) {
            int d = facing.ordinal();
            String direction = facing.asset();
            BufferedImage idle = costumeSource("movement/idle-" + direction + ".png", hoodieMask, shellMask, style, d, 0);
            BufferedImage body = costumeSource("attack-v1/bodies/" + direction + ".png", hoodieMask, shellMask, style, d, 5);
            var arms = new BufferedImage[4];
            for (int a = 0; a < 4; a++) {
                arms[a] = costumeSource("attack-v1/arms-front/" + direction + "-" + PHASES[a] + ".png", hoodieMask, shellMask, style, d, 6 + a);
            }
            for (int w = -1; w < 4; w++) {
                int index = w + 1, bob = w < 0 ? 0 : w % 2;
                BufferedImage original = w < 0 ? idle : costumeSource("movement/" + direction + "-" + w + ".png", hoodieMask, shellMask, style, d, 1 + w);
                BufferedImage shared = copy(original);
                // A single approved contour/face per direction, translated by the native gait bob.
                for (int y = 0; y < 37 + bob; y++) {
                    for (int x = 0; x < 64; x++) { shared.setRGB(x, y, y < bob ? 0 : idle.getRGB(x, y - bob)); }
                }
                motion[d][index] = shared;
                composedFrames++;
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
                    composedFrames++;
                }
            }
        }
        BufferedImage paperSheet = read("attack-v1/paper-ball-sheet.png", 64, 16);
        for (int phase = 0; phase < 4; phase++) { paper[phase] = paperSheet.getSubimage(phase * 16, 0, 16, 16); }
        MvpFlinchSprites prepared;
        try { prepared = new MvpFlinchSprites(style, hoodieMask, shellMask); }
        catch (IOException error) {
            prepared = null;
            System.getLogger(MvpBoogiSprites.class.getName()).log(System.Logger.Level.WARNING, "Hit sprite unavailable", error);
        }
        flinch = prepared;
    }

    // 방향과 걷기 및 공격 자세에 맞는 프레임을 반환한다.
    public BufferedImage frame(MvpPlayerAnimation.Pose pose) {
        int d = pose.facing().ordinal(), w = pose.walkFrame() + 1;
        return pose.attackFrame() < 0 ? motion[d][w] : attack[d][w][pose.attackFrame()];
    }

    // 피격 에셋이 없거나 재생 시간이 끝나면 기본 자세를 사용한다.
    MvpFlinchSprites.Frame hitFrame(MvpPlayerAnimation.Pose pose, long ageNanos) {
        return flinch == null ? null : flinch.frame(pose, ageNanos);
    }

    // 발사체가 나타난 뒤 경과 시간에 맞는 종이 뭉치 프레임을 반환한다.
    public BufferedImage projectileFrame(long ageNanos) {
        return paper[(int) (Math.max(0, ageNanos) / 80_000_000L % paper.length)];
    }

    // 외형 조합별 앞뒤 정지 미리보기 이미지를 준비한다.
    Map<PlayerOutfit.Body, IdlePreview> idlePreviews() throws IOException {
        BufferedImage hoodieMask = read("costumes/hoodie-mask.png", 640, 256);
        BufferedImage shellMask = read("costumes/shell-mask.png", 640, 256);
        int front = MvpPlayerAnimation.Facing.DOWN.ordinal(), rear = MvpPlayerAnimation.Facing.UP.ordinal();
        var previews = new HashMap<PlayerOutfit.Body, IdlePreview>();
        for (var hoodie : PlayerOutfit.Hoodie.values()) {
            for (var shell : PlayerOutfit.Shell.values()) {
                var style = new PlayerOutfit.Body(hoodie, shell);
                previews.put(style, new IdlePreview(tint(motion[front][0], hoodieMask, shellMask, style, front, 0),
                        tint(motion[rear][0], hoodieMask, shellMask, style, rear, 0)));
            }
        }
        return Map.copyOf(previews);
    }

    // 기본 크기인 64×64 이미지를 읽는다.
    private static BufferedImage read(String relative) throws IOException {
        return read(relative, 64, 64);
    }

    // Columns: idle, four walking frames, armless body, four attack arms. Rows follow Facing.
    private static BufferedImage costumeSource(String path, BufferedImage hoodieMask, BufferedImage shellMask,
            PlayerOutfit.Body style, int direction, int column) throws IOException {
        return tint(read(path), hoodieMask, shellMask, style, direction, column);
    }

    // 마스크가 가리키는 후드와 등껍질 픽셀의 색을 바꾼다.
    static BufferedImage tint(BufferedImage source, BufferedImage hoodieMask, BufferedImage shellMask,
            PlayerOutfit.Body style, int direction, int column) {
        if (style.hoodie() == PlayerOutfit.Hoodie.BASIC) { hoodieMask = null; }
        if (style.shell() == PlayerOutfit.Shell.BASIC) { shellMask = null; }
        if (hoodieMask == null && shellMask == null) { return source; }
        BufferedImage tinted = copy(source);
        boolean mint = style.hoodie() == PlayerOutfit.Hoodie.MINT;
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                int atlasX = column * 64 + x;
                int atlasY = direction * 64 + y;
                int original = source.getRGB(x, y);
                if (shellMask != null && (shellMask.getRGB(atlasX, atlasY) >>> 24) != 0) {
                    boolean shaded = original == 0xff7796c1;
                    int color = style.shell() == PlayerOutfit.Shell.GREEN
                            ? (shaded ? 0xff397747 : 0xff83b865)
                            : (shaded ? 0xff1b1d26 : 0xff4e515e);
                    tinted.setRGB(x, y, color);
                } else if (hoodieMask != null && (hoodieMask.getRGB(atlasX, atlasY) >>> 24) != 0) {
                    tinted.setRGB(x, y, switch (original) {
                        case 0xff273152 -> mint ? 0xff25594f : 0xff76521e;
                        case 0xff404d76 -> mint ? 0xff448c78 : 0xffcf9a31;
                        case 0xff7796c1 -> mint ? 0xff75bea2 : 0xffe9bc58;
                        case 0xffa7bbd7 -> mint ? 0xffa9e2c7 : 0xffffe194;
                        default -> original;
                    });
                }
            }
        }
        return tinted;
    }

    // 설정된 에셋 폴더나 클래스패스에서 이미지를 읽는다.
    static BufferedImage read(String relative, int width, int height) throws IOException {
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

    // 이미지를 디코딩하고 예상한 크기인지를 확인한다.
    private static BufferedImage decode(InputStream stream, String name, int width, int height) throws IOException {
        BufferedImage image = ImageIO.read(stream);
        if (image == null || image.getWidth() != width || image.getHeight() != height) {
            throw new IOException("Expected native" + width + "x" + height + " sprite: " + name);
        }
        return image;
    }

    // 원본 프레임 픽셀을 수정 가능한 새 이미지로 복사한다.
    private static BufferedImage copy(BufferedImage source) {
        var image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 64, 64, source.getRGB(0, 0, 64, 64, null, 0, 64), 0, 64);
        return image;
    }

    // 세로 오프셋을 적용해 레이어의 보이는 픽셀을 합성한다.
    private static void over(BufferedImage target, BufferedImage layer, int bob) {
        for (int y = 0; y < 64 - bob; y++) {
            for (int x = 0; x < 64; x++) {
                int color = layer.getRGB(x, y);
                if ((color >>> 24) != 0) { target.setRGB(x, y + bob, color); }
            }
        }
    }

    // 지정한 색이 부기의 피부색 팔레트에 있는지 확인한다.
    private static boolean skin(int color) { return color == 0xffffedd8 || color == 0xffdcc1ab; }

    // 연결된 피부색 픽셀을 찾아 발을 복원할 마스크를 만든다.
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
