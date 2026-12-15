import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/** 원본 UI, 실제 E 입력, 고정 3×3 인벤토리와 강화된 전투 표시를 검사한다. */
public final class MvpItemsScreenTest {
    private MvpItemsScreenTest() { }

    public static void main(String[] args) throws Exception {
        Path output = Files.createTempDirectory(Files.createDirectories(Path.of("build/items")), "screens-");
        SwingUtilities.invokeAndWait(() -> {
            try {
                nativeArt();
                defaultGoldenRoom(output);
                choiceAndInventory(output);
                fieldDrop(output);
                movementAndCadence();
                returningVisual();
                var clock = new AtomicLong();
                var companion = MvpItemsTest.bossWith(MvpItemCatalog.Item.NAMELESS_TEAMMATE);
                var screen = attach(companion, clock); save(screen, output.resolve("companion.png")); screen.leaveRoom();
            } catch (Exception error) { throw new AssertionError(error); }
        });
        System.out.println("ALL ITEM SCREEN TESTS PASSED: native HUD slots, twenty icons, personal choices, responsive inventory tooltips, movement, firing cadence and returning notes");
        System.out.println("ITEM_ARTIFACTS=" + output.toAbsolutePath());
    }

    private static void nativeArt() throws Exception {
        var sprites = new MvpSprites();
        Path assets = Files.isDirectory(Path.of("FinalGame/assets")) ? Path.of("FinalGame/assets") : Path.of("assets");
        for (var item : MvpItemCatalog.Item.values()) {
            var source = ImageIO.read(assets.resolve(item.assetPath()).toFile());
            var loaded = sprites.item(item.id);
            check(loaded != null && loaded.getWidth() == 32 && loaded.getHeight() == 32, "Native item icon loaded: " + item.id);
            for (int y = 0; y < 32; y++) { for (int x = 0; x < 32; x++) {
                check(source.getRGB(x, y) == loaded.getRGB(x, y), "Authored icon pixels are preserved");
            } }
        }
        check(sprites.hudArt().itemSlot(false) != null && sprites.hudArt().itemSlot(true) != null,
                "The authored empty and filled inventory slots are available");
    }

    private static void fieldDrop(Path output) throws Exception {
        var clock = new AtomicLong();
        var screen = new MvpGameScreen(clock::get, false);
        var sent = new java.util.ArrayList<GameInput>();
        screen.enterRoom("P1", sent::add);
        screen.showLobby(new LobbySnapshot("R1", LobbySnapshot.Phase.PLAYING,
                List.of(new LobbySnapshot.Member("P1", true), new LobbySnapshot.Member("P2", true))));
        var module = MvpGameModule.randomRooms();
        var setup = MvpGameModule.RANDOM_PLAN.setup("R1", "1".repeat(32), List.of("P1","P2"), 0);
        var initial = module.snapshot(module.start(setup).nextState());
        var p = initial.players().getFirst();
        var drop = new GameSnapshot.ItemOffer("I1", "red-pen", p.x()+74, p.y()+14, 0, null);
        var game = new GameSnapshot(1, initial.phase(), 1, initial.players(), List.of(), List.of(), List.of(),
                initial.dungeon(), List.of(drop));
        screen.showGame(new VerifiedSnapshot(1, "R1", setup.matchId(), MvpGameModule.RANDOM_PLAN.rulesVersion(),
                1, "0".repeat(64), game));
        save(screen, output.resolve("field-drop.png"), 1120, 630);
        key(screen, KeyEvent.VK_E, false); key(screen, KeyEvent.VK_E, true);
        check(sent.stream().filter(GameInput.Interact.class::isInstance).count() == 1, "default dungeon E takes a drop");
        var equipped = new GameSnapshot.Player(p.playerId(), p.x(), p.y(), p.hp(), p.maxHp(), p.gold(),
                p.potions(), List.of(drop.itemId()), 0);
        var collected = new GameSnapshot(2, initial.phase(), 1, List.of(equipped, initial.players().getLast()),
                List.of(), List.of(), List.of(), initial.dungeon(), List.of());
        screen.showGame(new VerifiedSnapshot(1, "R1", setup.matchId(), MvpGameModule.RANDOM_PLAN.rulesVersion(),
                2, "0".repeat(64), collected));
        screen.discoveryNotice("말라붙은 빨간 펜 등록");
        save(screen, output.resolve("discovery.png"), 1120, 630);
        clock.set(3_000_000_000L);
        save(screen, output.resolve("expired.png"), 1120, 630);
        var shown = ImageIO.read(output.resolve("discovery.png").toFile());
        var expired = ImageIO.read(output.resolve("expired.png").toFile());
        check(java.util.stream.IntStream.range(70,90).anyMatch(y ->
                shown.getRGB(560,y) == 0xffffda84 && expired.getRGB(560,y) != 0xffffda84), "notice expires");
        screen.leaveRoom();
    }

    private static void defaultGoldenRoom(Path output) throws Exception {
        var rig = MvpGoldenRoomTest.started(MvpGoldenRoomTest.safeSeed());
        MvpGoldenRoomTest.enter(rig, "GOLD");
        var clock = new AtomicLong();
        var screen = new MvpGameScreen(clock::get, false);
        screen.enterRoom("P1", input -> { rig.driver().submit("P1", input); return true; });
        screen.showLobby(new LobbySnapshot("R1", LobbySnapshot.Phase.PLAYING,
                List.of(new LobbySnapshot.Member("P1", true), new LobbySnapshot.Member("P2", true))));
        publishDefault(screen, MvpItemsTest.game(rig));
        check(((javax.swing.JLabel) find(screen.component(), "controls")).getText().contains("내 보상 1개 선택"),
                "The default dungeon shows the golden-room E hint");
        save(screen, output.resolve("default-gold-room.png"), 1120, 630);
        var choice = MvpItemsTest.game(rig).itemOffers().stream().filter(o -> "P1".equals(o.ownerPlayerId())).findFirst().orElseThrow();
        MvpItemsTest.moveTo(rig, "P1", choice.x(), choice.y());
        clock.addAndGet(50_000_000L); publishDefault(screen, MvpItemsTest.game(rig));
        key(screen, KeyEvent.VK_E, false); key(screen, KeyEvent.VK_E, true);
        rig.driver().step(); clock.addAndGet(50_000_000L); publishDefault(screen, MvpItemsTest.game(rig));
        check(MvpItemsTest.player(rig, "P1").items().contains(choice.itemId())
                && MvpItemsTest.game(rig).itemOffers().size() == 3, "Default-screen E claims exactly one personal reward");
        save(screen, output.resolve("default-gold-chosen.png"), 1120, 630);
        MvpItemsTest.pick(rig, "P2", MvpItemsTest.game(rig).itemOffers().getFirst());
        clock.addAndGet(50_000_000L); publishDefault(screen, MvpItemsTest.game(rig));
        key(screen, KeyEvent.VK_E, false); key(screen, KeyEvent.VK_E, true);
        check(((javax.swing.JLabel) find(screen.component(), "inputLabel")).getText().contains("이미 선택"),
                "An empty default golden room explains that the reward was already claimed");
        screen.leaveRoom();
    }

    private static void publishDefault(MvpGameScreen screen, GameSnapshot game) {
        screen.showGame(new VerifiedSnapshot(1, "R1", "1".repeat(32), MvpGameModule.RANDOM_PLAN.rulesVersion(),
                1, "0".repeat(64), game));
    }

    private static void choiceAndInventory(Path output) throws Exception {
        var rig = MvpItemsTest.started(17, false);
        var clock = new AtomicLong(); var screen = attach(rig, clock);
        save(screen, output.resolve("gold-choice.png"));
        var choice = MvpItemsTest.game(rig).itemOffers().stream().filter(o -> "P1".equals(o.ownerPlayerId())).findFirst().orElseThrow();
        MvpItemsTest.moveTo(rig, "P1", choice.x(), choice.y());
        clock.addAndGet(50_000_000L); publish(screen, MvpItemsTest.game(rig));
        save(screen, output.resolve("focused-choice.png"));
        key(screen, KeyEvent.VK_E, false); key(screen, KeyEvent.VK_E, true);
        rig.driver().step(); clock.addAndGet(50_000_000L); publish(screen, MvpItemsTest.game(rig));
        check(screen.displayedGame().players().getFirst().items().contains(choice.itemId())
                && screen.displayedGame().itemOffers().size() == 3, "The actual E binding acquires and preserves the inventory through presentation");
        save(screen, output.resolve("chosen.png"));

        var all = new MvpRunItems(); for (var item : MvpItemCatalog.Item.values()) { all.acquire(item); }
        var game = MvpItemsTest.game(rig);
        var old = game.players().getFirst();
        var player = new GameSnapshot.Player(old.playerId(), old.x(), old.y(), 123, 140, 35, 2, all.owned(), 1);
        var full = new GameSnapshot(game.tick() + 1, game.phase(), game.stageId(), List.of(player, game.players().getLast()),
                game.monsters(), game.bullets(), game.pickups(), game.dungeon(), game.itemOffers());
        clock.addAndGet(50_000_000L); publish(screen, full);
        save(screen, output.resolve("inventory-all.png"));
        for (var size : List.of(new int[] {1120, 630}, new int[] {1360, 760}, new int[] {1920, 1080})) {
            save(screen, output.resolve("inventory-" + size[0] + "x" + size[1] + ".png"), size[0], size[1]);
            var arena = (JComponent) find(screen.component(), "gameArena");
            var visible = new HashSet<String>();
            for (int y = 0; y < arena.getHeight(); y += 7) {
                for (int x = 0; x < arena.getWidth(); x += 7) {
                    String tooltip = arena.getToolTipText(new MouseEvent(arena, MouseEvent.MOUSE_MOVED, 0, 0, x, y, 0, false));
                    if (tooltip != null) { visible.add(tooltip); }
                }
            }
            check(visible.size() == 9, "The inventory stays a fixed three-by-three grid at " + size[0] + "x" + size[1]);
            for (var item : MvpItemCatalog.all().stream().filter(item -> player.items().contains(item.id)).limit(9).toList()) {
                check(visible.contains("<html>" + item.name + "<br>" + item.description + "</html>"),
                        "Each of the nine visible slots describes the correct item at " + size[0] + "x" + size[1] + ": " + item.id);
            }
        }
        screen.leaveRoom();
    }

    private static void movementAndCadence() {
        var rig = MvpItemsTest.acquired(MvpItemCatalog.Item.WORN_SNEAKERS);
        var clock = new AtomicLong(); var screen = attach(rig, clock);
        key(screen, KeyEvent.VK_D, false);
        for (int i = 0; i < 10; i++) {
            clock.addAndGet(50_000_000L); screen.pulse(); rig.driver().step(); publish(screen, MvpItemsTest.game(rig));
            check(Math.abs(screen.displayedGame().players().getFirst().x() - MvpItemsTest.player(rig, "P1").x()) <= 4,
                    "Predicted movement uses the same upgraded speed as the server");
        }
        key(screen, KeyEvent.VK_D, true); screen.leaveRoom();
        int basic = shotsInThreeSeconds(MvpItemsTest.started(17, false));
        int coffee = shotsInThreeSeconds(MvpItemsTest.acquired(MvpItemCatalog.Item.LATE_COFFEE));
        check(basic >= 10 && coffee >= basic + 2, "Held-arrow firing really benefits from the twenty-percent attack-rate item: " + basic + "/" + coffee);
    }

    private static int shotsInThreeSeconds(MvpItemsTest.Rig rig) {
        var clock = new AtomicLong(); var screen = attach(rig, clock);
        var ids = new HashSet<String>(); key(screen, KeyEvent.VK_RIGHT, false);
        for (int i = 0; i < 60; i++) {
            clock.addAndGet(50_000_000L); screen.pulse(); rig.driver().step(); publish(screen, MvpItemsTest.game(rig));
            for (var bullet : MvpItemsTest.friendly(rig)) { ids.add(bullet.entityId()); }
        }
        key(screen, KeyEvent.VK_RIGHT, true); screen.leaveRoom(); return ids.size();
    }

    private static void returningVisual() {
        var shot = new GameSnapshot.Bullet("B1", "P1", 100, 200);
        var flight = new MvpBulletFlight(shot, null, 0, 0, MvpRoomTemplate.OPEN, MvpRoomGrid.DUNGEON);
        flight.confirm(new GameSnapshot.Bullet("B1", "P1", 122, 200), 1, 50_000_000L, MvpRoomTemplate.OPEN, MvpRoomGrid.DUNGEON);
        flight.confirm(new GameSnapshot.Bullet("B1", "P1", 144, 200), 2, 100_000_000L, MvpRoomTemplate.OPEN, MvpRoomGrid.DUNGEON);
        var returning = new GameSnapshot.Bullet("B1", "P1", 122, 200);
        flight.confirm(returning, 3, 150_000_000L, MvpRoomTemplate.OPEN, MvpRoomGrid.DUNGEON);
        check(flight.frame(returning, 175_000_000L).x() < 122, "A returning projectile is displayed moving back rather than extrapolated outward");
    }

    private static MvpGameScreen attach(MvpItemsTest.Rig rig, AtomicLong clock) {
        var screen = new MvpGameScreen(clock::get, false);
        screen.enterRoom("P1", input -> { rig.driver().submit("P1", input); return true; });
        screen.showLobby(new LobbySnapshot("R1", LobbySnapshot.Phase.PLAYING,
                List.of(new LobbySnapshot.Member("P1", true), new LobbySnapshot.Member("P2", true))));
        publish(screen, MvpItemsTest.game(rig)); return screen;
    }
    private static void publish(MvpGameScreen screen, GameSnapshot game) {
        screen.showGame(new VerifiedSnapshot(1, "R1", "1".repeat(32), MvpGameModule.ITEM_PLAN.rulesVersion(), 1, "0".repeat(64), game));
    }
    private static void key(MvpGameScreen screen, int code, boolean release) {
        var root = screen.component();
        Object name = root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke(code, 0, release));
        root.getActionMap().get(name).actionPerformed(new ActionEvent(root, ActionEvent.ACTION_PERFORMED, name.toString()));
    }
    private static void save(MvpGameScreen screen, Path output) throws Exception {
        save(screen, output, 1120, 900);
    }
    private static void save(MvpGameScreen screen, Path output, int width, int height) throws Exception {
        var root = screen.component(); root.setSize(width, height); layout(root);
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics(); try { root.printAll(g); } finally { g.dispose(); }
        ImageIO.write(image, "png", output.toFile());
    }
    private static Component find(Container parent, String name) {
        for (var child : parent.getComponents()) {
            if (name.equals(child.getName())) { return child; }
            if (child instanceof Container nested) {
                var found = find(nested, name);
                if (found != null) { return found; }
            }
        }
        return null;
    }
    private static void layout(Container parent) {
        parent.doLayout(); for (Component child : parent.getComponents()) { if (child instanceof Container nested) { layout(nested); } }
    }
    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
