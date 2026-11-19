package networkgame.client.view;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;

import networkgame.game.api.GameInput;
import networkgame.game.api.GameModule;
import networkgame.game.api.GameSnapshot;
import networkgame.game.coop.MvpGameModule;

// 스냅샷에 골드가 있을 때와 사라졌을 때 협동 화면의 렌더링이 바뀌는지 확인한다.
public final class MvpGoldScreenTest {
    private MvpGoldScreenTest() { }
    public static void main(String[] args) throws Exception {
        Path output = Files.createTempDirectory(Files.createDirectories(Path.of("build/gold-preview")), "screen-");
        MvpGameModule module = new MvpGameModule();
        var state = module.start(MvpGameModule.PLAN.setup("R1", "1".repeat(32), List.of("P1", "P2"), 0)).nextState();
        var renderer = new MvpArenaRenderer(new MvpSprites());
        var before = module.snapshot(state);
        BufferedImage visible = paint(renderer, before);
        ImageIO.write(visible, "png", output.resolve("gold-before.png").toFile());
        for (int i = 0; i < 8; i++) {
            module.handle(state, new GameModule.ActorContext("P1"), new GameInput.Move(1, 0));
            module.advance(state, i + 1);
        }
        var after = module.snapshot(state);
        if (!after.pickups().isEmpty()) { throw new AssertionError("Gold should disappear after contact"); }
        BufferedImage collected = paint(renderer, after);
        ImageIO.write(collected, "png", output.resolve("gold-after.png").toFile());
        if (visible.getRGB(245, 110) == collected.getRGB(245, 110)) {
            throw new AssertionError("Gold renderer must change after pickup");
        }
        System.out.println("GOLD_SCREEN_ARTIFACTS=" + output.toAbsolutePath());
    }
    private static BufferedImage paint(MvpArenaRenderer renderer, GameSnapshot view) {
        BufferedImage image = new BufferedImage(720, 420, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        renderer.accept(view, "P1", 1);
        renderer.paint(graphics, view, "P1", 1, null);
        graphics.dispose();
        return image;
    }
}
