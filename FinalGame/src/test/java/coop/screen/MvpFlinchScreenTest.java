import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** 원본 움찔 프레임, 장착 색상, 보행 기준점과 130ms 뒤 복귀를 검사한다. */
public final class MvpFlinchScreenTest {
    private MvpFlinchScreenTest() { }

    public static void main(String[] args) throws Exception {
        Path root = Files.isDirectory(Path.of("FinalGame/assets")) ? Path.of("FinalGame/assets") : Path.of("assets");
        var source = ImageIO.read(root.resolve("sprites/pixel-grid-v2/hit-v1/flinch/flinch-sheet.png").toFile());
        for (var hoodie : PlayerOutfit.Hoodie.values()) { for (var shell : PlayerOutfit.Shell.values()) {
            var style = new PlayerOutfit.Body(hoodie, shell);
            var sprites = new MvpBoogiSprites(style);
            for (var facing : MvpPlayerAnimation.Facing.values()) { for (int walk = -1; walk < 4; walk++) {
                var pose = new MvpPlayerAnimation.Pose(facing, walk, -1);
                for (int phase = 0; phase < 2; phase++) {
                    var frame = sprites.hitFrame(pose, phase == 0 ? 0 : 70_000_000L);
                    check(frame != null && frame.image().getWidth() == 64, "Native hit frame is loaded");
                    check(frame == sprites.hitFrame(new MvpPlayerAnimation.Pose(facing,walk,2), phase == 0 ? 0 : 70_000_000L),
                            "An active shot does not reset the hit pose or walking step");
                    int left = (phase*5+walk+1)*64, top = facing.ordinal()*64;
                    for (int y = 0; y < 64; y++) { for (int x = 0; x < 64; x++) {
                        int original = source.getRGB(left+x, top+y), actual = frame.image().getRGB(x,y);
                        check(original >>> 24 == actual >>> 24, "Costume tint preserves the authored silhouette");
                        if (style.equals(PlayerOutfit.DEFAULT.body())) { check(original == actual, "Basic hit frame preserves every authored pixel"); }
                        if (y >= 55) { check(actual == sprites.frame(pose).getRGB(x,y), "The current walking feet retain their exact anchor"); }
                    } }
                }
                check(sprites.hitFrame(pose, -1) == null && sprites.hitFrame(pose, 130_000_000L) == null,
                        "The non-looping hit pose ends after exactly 130ms");
            } }
        } }
        System.out.println("ALL FLINCH TESTS PASSED: forty native poses, nine outfits, walking feet, attack continuity and timed recovery");
    }

    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
