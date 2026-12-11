import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;
import javax.swing.Icon;
import javax.swing.SwingUtilities;

/** 반 칸 체력, 강화 후 칸 수, 피격 무적 표시와 체력 감소 아이템의 연출을 검사한다. */
public final class MvpHealthScreenTest {
    private MvpHealthScreenTest() { }

    public static void main(String[] args) throws Exception {
        Path output = Files.createTempDirectory(Files.createDirectories(Path.of("build/health")), "screens-");
        SwingUtilities.invokeAndWait(() -> {
            try {
                shellUnits();
                hitFeedback();
                screen(output);
            } catch (Exception error) { throw new AssertionError(error); }
        });
        System.out.println("ALL HEALTH SCREEN TESTS PASSED: half-shell units, added containers, timed hit blink, shields and capacity reduction");
        System.out.println("HEALTH_ARTIFACTS=" + output.toAbsolutePath());
    }

    private static void shellUnits() {
        var art = new MvpSprites().hudArt();
        var full = icon(art.shells(6, 6));
        var hurt = icon(art.shells(5, 6));
        check(full.getWidth() == 60 && icon(art.shells(8, 8)).getWidth() == 82
                && icon(art.shells(10, 10)).getWidth() == 104, "Health upgrades add an actual fourth and fifth shell");
        var half = icon(art.shells(1, 2));
        var empty = icon(art.shells(0, 2));
        var two = icon(art.shells(4, 6));
        for (int y = 0; y < 18; y++) { for (int x = 0; x < 16; x++) {
            check(hurt.getRGB(44 + x, y) == half.getRGB(x, y), "One lost HP changes the third full shell to a half shell");
            check(two.getRGB(44 + x, y) == empty.getRGB(x, y), "Two lost HP empty one shell");
            check(hurt.getRGB(x, y) == full.getRGB(x, y), "Undamaged shells retain their original pixels");
        } }
    }

    private static void hitFeedback() {
        long hitAt = 50_000_000L;
        var renderer = new MvpArenaRenderer(new MvpSprites());
        var before = world(6, 6, 0, List.of());
        var after = world(5, 6, 0, List.of());
        renderer.accept(before, "P1", 0); renderer.accept(after, "P1", hitAt);
        var dim = render(renderer, after, hitAt);
        var visible = render(renderer, after, hitAt + 90_000_000L);
        check(differences(dim, visible) > 40, "A hit visibly blinks the character");
        check(differences(render(renderer,after,hitAt+180_000_000L),render(renderer,after,hitAt+270_000_000L))>40,
                "The native flinch is followed by blinking during the remaining immunity");
        renderer.accept(after, "P1", hitAt + 200_000_000L);
        check(differences(render(new MvpArenaRenderer(new MvpSprites()), after, 0), render(renderer, after, hitAt + 1_000_000_000L)) == 0,
                "Repeated snapshots do not extend the one-second hit blink");
        renderer.reset();
        var shielded = world(6, 6, 1, List.of("last-bandage"));
        var blocked = world(6, 6, 0, List.of("last-bandage"));
        renderer.accept(shielded, "P1", 0); renderer.accept(blocked, "P1", hitAt);
        check(differences(render(renderer, blocked, hitAt), render(renderer, blocked, hitAt + 90_000_000L)) > 40,
                "A shield block shows the protected interval even without health loss");
        renderer.reset();
        var reduced = world(4, 4, 0, List.of("broken-clock"));
        renderer.accept(before, "P1", 0); renderer.accept(reduced, "P1", hitAt);
        check(differences(render(renderer, reduced, hitAt), render(renderer, reduced, hitAt + 90_000_000L)) == 0,
                "A maximum-health cost does not create a false damage animation");
        var sounds = new ArrayList<MvpSound>();
        var feedback = new MvpDamageFeedback(() -> true);
        feedback.accept(before, reduced, "P1", hitAt, sounds::add);
        check(sounds.isEmpty() && feedback.vignetteMillis(hitAt) == 0, "A capacity reduction does not play hurt or flash the screen");
    }

    private static void screen(Path output) throws Exception {
        var rig = MvpItemsTest.started(17, false);
        var source = MvpItemsTest.game(rig);
        var clock = new AtomicLong();
        var screen = new MvpGameScreen(clock::get, false);
        screen.enterRoom("P1", input -> true);
        screen.showLobby(new LobbySnapshot("R1", LobbySnapshot.Phase.PLAYING,
                List.of(new LobbySnapshot.Member("P1", true), new LobbySnapshot.Member("P2", true))));
        for (int i = 0; i < 3; i++) {
            var old = source.players().getFirst();
            var player = new GameSnapshot.Player(old.playerId(), old.x(), old.y(), i == 0 ? 6 : i == 1 ? 5 : 7,
                    i == 2 ? 8 : 6, 0, 0, i == 2 ? List.of("attendance-slip") : List.of(), 0);
            var game = new GameSnapshot(source.tick() + i, source.phase(), source.stageId(),
                    List.of(player, source.players().getLast()), source.monsters(), source.bullets(), source.pickups(), source.dungeon(), source.itemOffers());
            clock.set(i * 50_000_000L);
            screen.showGame(new VerifiedSnapshot(1, "R1", "1".repeat(32), MvpGameModule.ITEM_PLAN.rulesVersion(), i + 1, "0".repeat(64), game));
            var root = screen.component(); root.setSize(1120, 630); layout(root);
            var image = new BufferedImage(1120, 630, BufferedImage.TYPE_INT_RGB);
            var g = image.createGraphics(); try { root.printAll(g); } finally { g.dispose(); }
            ImageIO.write(image, "png", output.resolve(List.of("start.png", "hit.png", "upgrade.png").get(i)).toFile());
        }
        screen.leaveRoom();
    }

    private static GameSnapshot world(int hp, int maxHp, int shield, List<String> items) {
        return new GameSnapshot(0, GameSnapshot.Phase.RUNNING, 1,
                List.of(new GameSnapshot.Player("P1", 200, 200, hp, maxHp, 0, 0, items, shield),
                        new GameSnapshot.Player("P2", 500, 200, 6, 6)), List.of(), List.of());
    }
    private static BufferedImage render(MvpArenaRenderer renderer, GameSnapshot world, long now) {
        var image = new BufferedImage(720, 420, BufferedImage.TYPE_INT_ARGB);
        // 체력 비용과 피격 점멸을 비교할 때 아이템 획득 이펙트는 별도로 둔다.
        Graphics2D g = image.createGraphics(); try { renderer.paint(g, world, "P1", now, null, 0, 0, false); } finally { g.dispose(); }
        return image;
    }
    private static int differences(BufferedImage first, BufferedImage second) {
        int count = 0;
        for (int y = 165; y < 200; y++) { for (int x = 200; x < 227; x++) {
            if (first.getRGB(x, y) != second.getRGB(x, y)) { count++; }
        } }
        return count;
    }
    private static BufferedImage icon(Icon icon) {
        var image = new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics(); try { icon.paintIcon(null, g, 0, 0); } finally { g.dispose(); }
        return image;
    }
    private static void layout(Container parent) {
        parent.doLayout(); for (Component child : parent.getComponents()) { if (child instanceof Container nested) { layout(nested); } }
    }
    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
