import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/** 실제 화면 픽셀과 레이아웃으로 작은 게임 영역이 다시 생기지 않는지 확인한다. */
public final class MvpViewportScreenTest {
    private MvpViewportScreenTest() { }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(System.getProperty("mvp.viewport.artifacts", "build/mvp-viewport"));
        Files.createDirectories(root);
        Path output = Files.createTempDirectory(root, "screens-");
        SwingUtilities.invokeAndWait(() -> {
            try {
                for (Dimension size : List.of(new Dimension(1920, 1080), new Dimension(1120, 630), new Dimension(1360, 760))) {
                    fillsAvailableSpace(size, output);
                }
                recentChatKeepsTheArenaSize();
                hitboxesFollowMapMode();
                roomAndMapSize(output);
            } catch (IOException failure) { throw new AssertionError(failure); }
        });
        System.out.println("ALL VIEWPORT TESTS PASSED: fitted room, visible doors, recent chat and stable arena size");
        System.out.println("VIEWPORT_ARTIFACTS=" + output.toAbsolutePath());
    }

    private static void fillsAvailableSpace(Dimension size, Path output) throws IOException {
        MvpGameScreen screen = screen();
        JComponent root = screen.component();
        root.setSize(size); layout(root);
        JComponent arena = (JComponent) find(root, "gameArena");
        ImageIO.write(render(root), "png", output.resolve("hud-normal-" + size.width + "x" + size.height + ".png").toFile());
        key(screen, java.awt.event.KeyEvent.VK_TAB);
        ImageIO.write(render(root), "png", output.resolve("hud-expanded-" + size.width + "x" + size.height + ".png").toFile());
        key(screen, java.awt.event.KeyEvent.VK_M);
        BufferedImage painted = render(arena);
        Rectangle bounds = paintedBounds(painted);
        double occupied = Math.max((double) bounds.width / arena.getWidth(), (double) bounds.height / arena.getHeight());
        Path screenshot = output.resolve("viewport-" + size.width + "x" + size.height + ".png");
        ImageIO.write(render(root), "png", screenshot.toFile());
        System.out.printf(Locale.ROOT, "VIEWPORT %dx%d arena=%dx%d art=%dx%d occupied=%.3f frame=%s%n",
                size.width, size.height, arena.getWidth(), arena.getHeight(), bounds.width, bounds.height, occupied, screenshot);
        screen.leaveRoom();
        check(arena.getHeight() >= size.height * 0.70, "Empty chat must leave at least 70 percent of the game screen for the arena");
        check(occupied >= 0.90, "The room and doors must fill an available axis instead of leaving an integer-scale gap");
        check(bounds.x > 0 && bounds.y > 0 && bounds.getMaxX() < painted.getWidth() - 1
                && bounds.getMaxY() < painted.getHeight() - 1, "The four outside doors and walls must remain unclipped");
    }

    private static void roomAndMapSize(Path output) throws IOException {
        MvpGameScreen screen = screen();
        JComponent root = screen.component();
        var leave = new javax.swing.JButton("방 나가기");
        leave.setPreferredSize(new Dimension(110, 38));
        check(screen.placeRoomAction(leave), "The room action fits in the game HUD");
        root.setSize(1120, 672); layout(root);
        var arena = (JComponent) find(root, "gameArena");
        BufferedImage image = render(arena);
        check(arena.getBounds().equals(new Rectangle(0, 0, root.getWidth(), root.getHeight())),
                "The arena uses the whole component; native HUD overlays do not take layout rows or columns");
        check(!root.isOptimizedDrawingEnabled(), "Partial arena and caret repaints must composite the overlapping HUD");
        var local = (JComponent) find(root, "localPlayerHud");
        var partner = (JComponent) find(root, "partnerPlayerHud");
        var goldPanel = (JComponent) find(root, "matchGoldHud");
        check(local.getY() < partner.getY() && partner.getY() + partner.getHeight() < goldPanel.getY(),
                "The two approved player cards and coin plate keep their designed order");
        var health = (javax.swing.JLabel) find(root, "healthLabel");
        var partnerHealth = (javax.swing.JLabel) find(root, "partnerHealth");
        check(health.getIcon() != null && health.getIcon().getIconWidth() == 104 && partnerHealth.getIcon() != null,
                "Both players have five vertical turtle shells, without a visible numeric health label");
        check(health.getToolTipText().contains("100 / 100"), "The exact health remains accessible as a tooltip");
        var sprites = new MvpSprites();
        check(sprites.chatArt().available(), "Every approved chat component is available at runtime");
        MvpHudArt art = sprites.hudArt();
        check(art.shells(0, 100) != art.shells(1, 100) && art.shells(50, 100) != art.shells(100, 100),
                "Empty, partial and full health have distinct shell strips");
        ImageIO.write(render(root), "png", output.resolve("default-game-hud.png").toFile());
        root.setSize(1920, 1080); layout(root);
        screen.showChat("P1", "왼쪽은 내가 맡을게"); screen.showChat("P2", "좋아, 내려찍기 조심해!");
        key(screen, java.awt.event.KeyEvent.VK_ENTER); layout(root);
        ImageIO.write(render(root), "png", output.resolve("hud-chat-open-1920x1080.png").toFile());
        screen.showPing(38);
        root.setSize(760, 560); layout(root);
        for (String name : List.of("stageLabel", "selfLabel", "healthLabel", "matchGoldLabel", "gameChatInput", "movementKeys", "pingLabel")) {
            Component item = find(root, name);
            Rectangle box = SwingUtilities.convertRectangle(item.getParent(), item.getBounds(), root);
            check(root.getVisibleRect().contains(box), "Narrow game HUD keeps " + name + " within the screen");
        }
        ImageIO.write(render(root), "png", output.resolve("hud-chat-open-760x560.png").toFile());
        screen.leaveRoom();
    }

    private static void recentChatKeepsTheArenaSize() {
        MvpGameScreen screen = screen();
        JComponent root = screen.component();
        root.setSize(1120, 630); layout(root);
        JComponent arena = (JComponent) find(root, "gameArena");
        Rectangle before = arena.getBounds();
        for (int i = 0; i < 8; i++) { screen.showChat("P1", "message " + i); }
        layout(root);
        check(before.equals(arena.getBounds()), "New messages must not resize the arena or change its zoom");
        JTextField input = (JTextField) find(root, "gameChatInput");
        JComponent footer = (JComponent) input.getParent();
        MouseEvent hover = new MouseEvent(footer, MouseEvent.MOUSE_MOVED, 0, 0, 5, 0, 0, false);
        check(("<html>부기: message 4<br>"
                + "부기: message 5<br>부기: message 6<br>부기: message 7</html>").equals(footer.getToolTipText(hover)),
                "Hover shows only the four visible messages");
        MvpGameScreen reference = screen();
        reference.component().setSize(1120, 630); layout(reference.component());
        for (int i = 4; i <= 6; i++) { reference.showChat("P1", "message " + i); }
        JComponent referenceFooter = (JComponent) find(reference.component(), "gameChatInput").getParent();
        BufferedImage threeRows = render(referenceFooter);
        reference.showChat("P1", "message 7");
        check(!samePixels(threeRows, render(referenceFooter)), "The fourth message occupies its own row");
        check(samePixels(render(footer), render(referenceFooter)), "Only the four most recent messages appear in the compact footer");
        screen.showChat("P1", "<b> & history");
        check(footer.getToolTipText(hover).contains("&lt;b&gt; &amp; history"), "Chat text cannot become tooltip markup");
        reference.leaveRoom();
        screen.leaveRoom();
    }

    private static void hitboxesFollowMapMode() {
        MvpGameScreen screen = screen();
        JComponent root = screen.component();
        root.setSize(1120, 672); layout(root);
        for (var mode : List.of(MvpGameScreen.MapMode.COMPACT, MvpGameScreen.MapMode.EXPANDED, MvpGameScreen.MapMode.HIDDEN)) {
            check(screen.mapMode() == mode, "Map shortcuts select the expected map");
            var off = render(root);
            screen.showHitboxes(true);
            var on = render(root);
            check(samePixels(off, on) == (mode == MvpGameScreen.MapMode.EXPANDED),
                    "Hitboxes are visible in combat and hidden under the expanded map: " + mode);
            screen.showHitboxes(false);
            check(samePixels(off, render(root)), "Turning hitboxes off restores the original HUD");
            key(screen, mode == MvpGameScreen.MapMode.COMPACT ? java.awt.event.KeyEvent.VK_TAB : java.awt.event.KeyEvent.VK_M);
        }
        screen.leaveRoom();
    }

    private static boolean samePixels(BufferedImage first, BufferedImage second) {
        if (first.getWidth() != second.getWidth() || first.getHeight() != second.getHeight()) { return false; }
        for (int y = 0; y < first.getHeight(); y++) {
            for (int x = 0; x < first.getWidth(); x++) { if (first.getRGB(x, y) != second.getRGB(x, y)) { return false; } }
        }
        return true;
    }

    private static void key(MvpGameScreen screen, int code) {
        JComponent root = screen.component();
        for (boolean release : new boolean[] {false, true}) {
            Object name = root.getInputMap(JComponent.WHEN_FOCUSED).get(javax.swing.KeyStroke.getKeyStroke(code, 0, release));
            if (name != null) { root.getActionMap().get(name).actionPerformed(new java.awt.event.ActionEvent(root, 0, name.toString())); }
        }
    }

    private static MvpGameScreen screen() {
        var screen = new MvpGameScreen(new AtomicLong()::get, false);
        screen.prepareOutfit(PlayerOutfit.DEFAULT).join();
        screen.enterRoom("P1", input -> true);
        screen.showNames(java.util.Map.of("P1", "부기", "P2", "친구"));
        screen.enableChat(message -> true);
        screen.showLobby(new LobbySnapshot("R1", LobbySnapshot.Phase.PLAYING,
                List.of(new LobbySnapshot.Member("P1", true), new LobbySnapshot.Member("P2", true))));
        var layout = new DungeonLayout(List.of(
                new DungeonLayout.Cell("FIGHT_1", DungeonLayout.Kind.NORMAL, 2, 2, -1, "STONE_COURT"),
                new DungeonLayout.Cell("FIGHT_2", DungeonLayout.Kind.NORMAL, 1, 2, 0),
                new DungeonLayout.Cell("GOLD", DungeonLayout.Kind.GOLD, 3, 2, 0),
                new DungeonLayout.Cell("SHOP", DungeonLayout.Kind.SHOP, 2, 3, 0),
                new DungeonLayout.Cell("BOSS", DungeonLayout.Kind.BOSS, 2, 1, 0)));
        var dungeon = GameSnapshot.Dungeon.beginStage(new GameSnapshot.RoomVisit("FIGHT_1", 1), null, layout).clearCurrent();
        var game = new GameSnapshot(0, GameSnapshot.Phase.RUNNING, 1,
                List.of(new GameSnapshot.Player("P1", 330, 210, 100, 100), new GameSnapshot.Player("P2", 430, 210, 100, 100)),
                List.of(), List.of(), dungeon);
        screen.showGame(new VerifiedSnapshot(1, "R1", "4".repeat(32), MvpGameModule.RANDOM_PLAN.rulesVersion(), 4, "0".repeat(64), game));
        return screen;
    }

    private static Rectangle paintedBounds(BufferedImage image) {
        int background = image.getRGB(0, 0);
        int left = image.getWidth(), right = -1, top = image.getHeight(), bottom = -1;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (image.getRGB(x, y) == background) { continue; }
                left = Math.min(left, x); right = Math.max(right, x);
                top = Math.min(top, y); bottom = Math.max(bottom, y);
            }
        }
        check(right >= left && bottom >= top, "The game arena must actually render");
        return new Rectangle(left, top, right - left + 1, bottom - top + 1);
    }

    private static BufferedImage render(JComponent component) {
        var image = new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try { component.printAll(g); } finally { g.dispose(); }
        return image;
    }

    private static Component find(Container parent, String name) {
        for (Component child : parent.getComponents()) {
            if (name.equals(child.getName())) { return child; }
            if (child instanceof Container nested) {
                Component found = find(nested, name);
                if (found != null) { return found; }
            }
        }
        return null;
    }

    private static void layout(Container parent) {
        parent.doLayout();
        for (Component child : parent.getComponents()) { if (child instanceof Container nested) { layout(nested); } }
    }

    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
