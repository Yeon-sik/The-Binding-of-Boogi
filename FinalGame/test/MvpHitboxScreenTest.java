import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.List;

public final class MvpHitboxScreenTest {
    public static void main(String[] args) {
        var frame = new GameSnapshot(1, GameSnapshot.Phase.RUNNING, 1,
                List.of(new GameSnapshot.Player("P1", 100, 100, 100, 100), new GameSnapshot.Player("P2", 180, 120, 0, 100)),
                List.of(new GameSnapshot.Monster("M1", "chaser", 300, 150, 40, 40),
                        new GameSnapshot.Monster("M2", MvpVscodeBossAttack.KIND_ID, 490, 190, 400, 400)), List.of());
        var on = new BufferedImage(720, 420, BufferedImage.TYPE_INT_RGB);
        var g = on.createGraphics();
        try { MvpArenaRenderer.paintHitboxes(g, frame); } finally { g.dispose(); }
        check(on.getRGB(100, 114) == Color.CYAN.getRGB() && on.getRGB(128, 114) == Color.CYAN.getRGB(),
                "living player bounds use the 28-unit collision body");
        check(on.getRGB(180, 134) != Color.CYAN.getRGB(), "hidden on downed players");
        check(on.getRGB(283, 150) == Color.ORANGE.getRGB() && on.getRGB(317, 150) == Color.ORANGE.getRGB(),
                "normal monster 17-unit hit radius");
        check(on.getRGB(490, 147) == Color.ORANGE.getRGB() && on.getRGB(490, 233) == Color.ORANGE.getRGB(),
                "boss 43-unit hit radius");
        System.out.println("PASS: player/monster/boss hitbox bounds and downed player");
    }

    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
