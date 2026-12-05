import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.Arrays;

/** 승인된 130ms 움찔 시트. 원본의 행 압축을 마스크에도 적용해 장착한 후드와 등껍질을 유지한다. */
final class MvpFlinchSprites {
    static final long DURATION_NANOS = 130_000_000L;
    record Frame(BufferedImage image, int hoodX, int hoodY) { }
    private static final int[][][] IMPACT_ROWS = {
        {{39,40,41,42,47},{39,40,41,42,44},{40,41,42,43,45},{39,40,41,42,44},{40,41,42,43,45}},
        {{37,38,40,41,44},{37,38,39,40,50},{38,39,41,42,45},{37,38,39,40,50},{38,39,40,41,44}},
        {{37,38,39,40,43},{37,38,39,41,45},{38,39,40,41,44},{37,38,39,40,43},{38,39,40,41,51}},
        {{37,39,40,42,43},{37,39,41,48,50},{38,40,41,43,44},{37,39,41,43,50},{38,40,41,42,44}}
    };
    private static final int[][][] RECOIL_ROWS = {
        {{39,47},{39,43},{40,42},{39,43},{40,44}},
        {{38,44},{38,40},{39,45},{38,40},{39,42}},
        {{38,43},{38,45},{39,44},{38,43},{39,41}},
        {{38,43},{38,48},{39,44},{38,41},{39,42}}
    };
    private final Frame[][][] frames = new Frame[4][5][2];

    // 정지와 네 보행 자세의 피격 프레임을 외형마다 한 번 준비한다.
    MvpFlinchSprites(PlayerOutfit.Body style, BufferedImage hoodieMask, BufferedImage shellMask) throws IOException {
        var sheet = MvpBoogiSprites.read("hit-v1/flinch/flinch-sheet.png", 640, 256);
        for (int direction = 0; direction < 4; direction++) {
            for (int step = 0; step < 5; step++) {
                for (int phase = 0; phase < 2; phase++) {
                    var original = sheet.getSubimage((phase * 5 + step) * 64, direction * 64, 64, 64);
                    int[] cuts = (phase == 0 ? IMPACT_ROWS : RECOIL_ROWS)[direction][step];
                    int shift = phase == 0 ? direction == 1 ? 2 : direction == 2 ? -2 : 0 : 0;
                    var hood = mask(hoodieMask, original, direction, step, cuts, shift, false);
                    var shell = mask(shellMask, original, direction, step, cuts, shift, true);
                    var image = MvpBoogiSprites.tint(original, hood, shell, style, 0, 0);
                    frames[direction][step][phase] = new Frame(image, shift, cuts.length);
                }
            }
        }
    }

    // 보행과 공격의 시계는 건드리지 않고 현재 발에 맞는 피격 그림만 선택한다.
    Frame frame(MvpPlayerAnimation.Pose pose, long ageNanos) {
        if (ageNanos < 0 || ageNanos >= DURATION_NANOS) { return null; }
        return frames[pose.facing().ordinal()][pose.walkFrame() + 1][ageNanos < 70_000_000L ? 0 : 1];
    }

    // artwork의 flinch/export-flinch.py와 같은 행 이동을 외형 마스크에 적용한다.
    private static BufferedImage mask(BufferedImage source, BufferedImage frame, int direction, int step,
            int[] cuts, int shift, boolean shell) {
        if (source == null) { return null; }
        var result = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        int targetY = cuts.length, bob = step == 0 ? 0 : (step - 1) % 2;
        for (int y = 0; y < 64; y++) {
            if (Arrays.binarySearch(cuts, y) >= 0) { continue; }
            for (int x = 0; x < 64; x++) {
                int targetX = x + (y < 37 + bob ? shift : 0);
                if (targetX < 0 || targetX >= 64 || (source.getRGB(step * 64 + x, direction * 64 + y) >>> 24) == 0) { continue; }
                int pixel = frame.getRGB(targetX, targetY);
                // 피격 표정과 새로 그은 검은 외곽선에는 등껍질 색을 덮지 않는다.
                if (shell && pixel != 0xff7796c1 && pixel != 0xffa7bbd7) { continue; }
                result.setRGB(targetX, targetY, 0xffffffff);
            }
            targetY++;
        }
        return result;
    }
}
