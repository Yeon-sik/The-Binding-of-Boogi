import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

public final class MvpEndingScreenTest {
    private static final long MS = 1_000_000L;

    public static void main(String[] args) throws Exception {
        Path frames = Files.createTempDirectory(Files.createDirectories(Path.of("build/mvp-ending")), "screens-");
        SwingUtilities.invokeAndWait(() -> {
            try { checkEnding(frames); }
            catch (Exception err) { throw new AssertionError(err); }
        });
        System.out.println("PASS: victory-only cutscene, preserved HUD, timed return, replay and skip. Frames: " + frames);
    }

    private static void checkEnding(Path frames) throws Exception {
        var time = new AtomicLong(MS);
        var screen = new MvpGameScreen(time::get, false);
        screen.enterRoom("P1", input -> true);
        var root = screen.component();
        root.setSize(1040, 826);
        layout(root);
        screen.showGame(frame(1, GameSnapshot.Phase.TRANSITION));
        check(screen.resultAnimationMillisRemaining() == 0, "intermediate stage");
        screen.showGame(frame(2, GameSnapshot.Phase.RUNNING));
        screen.showGame(frame(3, GameSnapshot.Phase.CLEARED));
        check(screen.resultAnimationMillisRemaining() == MvpEndingScene.DURATION_MS, "final cutscene starts");
        var arena = arena(root);
        Rectangle field = SwingUtilities.convertRectangle(arena.getParent(), arena.getBounds(), root);
        BufferedImage first = null, last = null;
        for (int ms : new int[]{450, 2_190, 5_200}) {
            time.set((ms + 1L) * MS);
            screen.showGame(frame(4, GameSnapshot.Phase.CLEARED));
            check(screen.resultAnimationMillisRemaining() == MvpEndingScene.DURATION_MS - ms, "deduplicated ending");
            var image = new BufferedImage(root.getWidth(), root.getHeight(), BufferedImage.TYPE_INT_RGB);
            var g = image.createGraphics(); root.paint(g); g.dispose();
            ImageIO.write(image, "PNG", frames.resolve("ending-" + ms + ".png").toFile());
            if (first == null) { first = image; }
            else {
                int changed = 0;
                for (int y = 0; y < image.getHeight(); y += 3) {
                    for (int x = 0; x < image.getWidth(); x += 3) {
                        if (image.getRGB(x, y) != last.getRGB(x, y)) {
                            check(field.contains(x, y), "HUD changed during ending");
                            changed++;
                        }
                    }
                }
                check(changed > 350, "distinct cutscene shots");
            }
            last = image;
        }
        time.set((MvpEndingScene.DURATION_MS + 1L) * MS);
        check(screen.resultAnimationMillisRemaining() == 0, "automatic return deadline");
        screen.leaveRoom();
        screen.enterRoom("P2", input -> true);
        screen.showGame(frame(1, GameSnapshot.Phase.FAILED));
        check(screen.resultAnimationMillisRemaining() == 0, "no victory on defeat");
        screen.showGame(frame(2, GameSnapshot.Phase.ABORTED));
        check(screen.resultAnimationMillisRemaining() == 0, "no victory on disconnect");
        screen.showGame(frame(3, GameSnapshot.Phase.CLEARED));
        int[] skips = {0};
        screen.onResultSkipped(() -> skips[0]++);
        Object escape = root.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
        root.getActionMap().get(escape).actionPerformed(null);
        screen.showGame(frame(4, GameSnapshot.Phase.CLEARED));
        check(skips[0] == 1 && screen.resultAnimationMillisRemaining() == 0, "skip survives duplicate terminal snapshot");
    }

    private static VerifiedSnapshot frame(int tick, GameSnapshot.Phase phase) {
        var world = new GameSnapshot(tick, phase, 2, List.of(new GameSnapshot.Player("P1", 100, 100, 80, 100),
                new GameSnapshot.Player("P2", 160, 100, 70, 100)), List.of(), List.of());
        return new VerifiedSnapshot(1, "R1", "ab".repeat(16), "mvp1", tick, "a".repeat(64), world);
    }

    private static Component arena(Container root) {
        for (var child : root.getComponents()) {
            if ("gameArena".equals(child.getName())) { return child; }
            if (child instanceof JComponent panel) {
                var nested = arena(panel);
                if (nested != null) { return nested; }
            }
        }
        return null;
    }
    private static void layout(Container root) {
        root.doLayout();
        for (var child : root.getComponents()) { if (child instanceof Container panel) { layout(panel); } }
    }
    private static void check(boolean valid, String message) { if (!valid) { throw new AssertionError(message); } }
}
