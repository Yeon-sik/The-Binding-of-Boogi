import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** 실제 상태 증가와 소모만 표시하고, 재접속·이동·부활을 획득으로 오인하지 않는지 검사한다. */
public final class MvpStatusEffectsTest {
    private static final long TICK = MvpGameRules.TICK_NANOS;
    private MvpStatusEffectsTest() { }

    public static void main(String[] args) {
        confirmedChanges();
        nonRewards();
        resets();
        actualGoldAndItem();
        actualShield();
        System.out.println("ALL STATUS EFFECT TESTS PASSED: healing, rewards, inventory, shield absorption, identity and resets");
    }

    private static GameSnapshot.Player player(int hp, long gold, int potions, List<String> items, int shield) {
        return new GameSnapshot.Player("P1", 300, 220, hp, 6, gold, potions, items, shield);
    }

    private static GameSnapshot snapshot(long tick, GameSnapshot.Player... players) {
        return new GameSnapshot(tick, GameSnapshot.Phase.RUNNING, 1, List.of(players), List.of(), List.of());
    }

    private static void accept(MvpPaperEffects effects, GameSnapshot snapshot) {
        effects.accept(snapshot, MvpRoomTemplate.OPEN, snapshot.tick() * TICK);
    }

    private static long count(MvpPaperEffects effects, MvpPaperEffects.Kind kind, long now) {
        return effects.active(now).stream().filter(mark -> mark.kind() == kind).count();
    }

    private static void confirmedChanges() {
        var effects = new MvpPaperEffects();
        var teammate = new GameSnapshot.Player("P2", 500, 220, 6, 6);
        accept(effects, snapshot(0, player(2, 10, 0, List.of("last-bandage"), 1), teammate));
        var received = snapshot(1, teammate, player(5, 15, 1, List.of("red-pen", "last-bandage"), 0));
        accept(effects, received);
        var kinds = EnumSet.noneOf(MvpPaperEffects.Kind.class);
        for (var mark : effects.active(TICK)) {
            kinds.add(mark.kind());
            check("P1".equals(mark.playerId()), "Effects follow the beneficiary ID even when rows reorder");
        }
        check(kinds.equals(EnumSet.of(MvpPaperEffects.Kind.HEAL, MvpPaperEffects.Kind.GOLD_PICKUP,
                MvpPaperEffects.Kind.ITEM_PICKUP, MvpPaperEffects.Kind.SHIELD_BREAK)), "Four independent confirmed changes produce four cues");
        accept(effects, received);
        accept(effects, snapshot(2, received.players().toArray(GameSnapshot.Player[]::new)));
        check(effects.active(2 * TICK).size() == 4, "Duplicate or unchanged inventories cannot replay effects");
        check(effects.active(TICK + MvpPaperEffects.Kind.HEAL.duration()).isEmpty(), "All four effects fully expire");
        effects.reset();
        accept(effects, snapshot(10, player(6, 20, 0, List.of(), 0)));
        accept(effects, snapshot(11, player(6, 10, 1, List.of(), 0)));
        check(count(effects, MvpPaperEffects.Kind.ITEM_PICKUP, 11 * TICK) == 1
                && count(effects, MvpPaperEffects.Kind.GOLD_PICKUP, 11 * TICK) == 0,
                "A bought potion displays acquisition while spending gold never looks like income");
    }

    private static void nonRewards() {
        var effects = new MvpPaperEffects();
        var items = List.of("red-pen", "late-coffee");
        accept(effects, snapshot(0, player(6, 20, 1, items, 0)));
        accept(effects, snapshot(1, player(5, 10, 0, List.of("late-coffee", "red-pen"), 0)));
        check(effects.active(TICK).stream().allMatch(mark -> mark.kind() == MvpPaperEffects.Kind.PLAYER_HIT),
                "Damage, spending, use and inventory reordering are not pickups");
        effects.reset();
        accept(effects, snapshot(10, player(6, 0, GameSnapshot.Player.NO_INVENTORY, List.of(), 0)));
        accept(effects, snapshot(11, player(6, 0, 2, List.of(), 0)));
        check(effects.active(11 * TICK).isEmpty(), "An inventory becoming visible is not a purchase");
        var joined = new GameSnapshot.Player("P2", 500, 220, 6, 6, 50, 3, List.of("red-pen"), 1);
        accept(effects, snapshot(12, player(6, 0, 2, List.of(), 0), joined));
        check(effects.active(12 * TICK).isEmpty(), "A joining player does not replay an entire existing inventory");
        effects.reset();
        accept(effects, snapshot(20, player(0, 0, 0, List.of(), 0)));
        accept(effects, snapshot(21, player(6, 10, 1, List.of("red-pen"), 0)));
        check(effects.active(21 * TICK).isEmpty(), "Restoring a downed player is not a fresh pickup batch");
    }

    private static void resets() {
        var effects = new MvpPaperEffects();
        var before = player(2, 0, 0, List.of("undo-key"), 0);
        var after = player(4, 20, 1, List.of(), 0);
        accept(effects, snapshot(0, before));
        accept(effects, snapshot(1, after));
        check(effects.active(TICK).isEmpty(), "Undo-key revival clears the old room without invented pickups");
        effects.reset();
        accept(effects, snapshot(10, before));
        accept(effects, snapshot(20, after));
        check(effects.active(20 * TICK).isEmpty(), "A reconnect gap establishes a fresh baseline");
        effects.reset();
        var visit1 = new GameSnapshot.Dungeon(new GameSnapshot.RoomVisit("FIGHT", 1), Set.of("FIGHT"), Set.of("FIGHT"));
        var visit2 = new GameSnapshot.Dungeon(new GameSnapshot.RoomVisit("GOLD", 2), Set.of("FIGHT", "GOLD"), Set.of("FIGHT"));
        effects.accept(new GameSnapshot(30, GameSnapshot.Phase.RUNNING, 1, List.of(player(2, 0, 0, List.of(), 0)),
                List.of(), List.of(), visit1), MvpRoomTemplate.OPEN, 30 * TICK);
        effects.accept(new GameSnapshot(31, GameSnapshot.Phase.RUNNING, 1, List.of(after), List.of(), List.of(), visit2),
                MvpRoomTemplate.OPEN, 31 * TICK);
        check(effects.active(31 * TICK).isEmpty(), "Entering a room never replays status changes from another room");
        accept(effects, snapshot(40, player(2, 0, 0, List.of(), 0)));
        accept(effects, snapshot(41, player(3, 0, 0, List.of(), 0)));
        check(!effects.active(41 * TICK).isEmpty(), "A real heal begins an effect");
        effects.accept(new GameSnapshot(42, GameSnapshot.Phase.FAILED, 1, List.of(after), List.of(), List.of()),
                MvpRoomTemplate.OPEN, 42 * TICK);
        check(effects.active(42 * TICK).stream().noneMatch(mark -> mark.kind().enemyProjectile()),
                "Finishing a game cannot invent a volley of hostile impacts");
    }

    private static void actualGoldAndItem() {
        var module = new MvpGameModule();
        var driver = new GameModuleDriver<>(module, MvpGameModule.PLAN.setup("R1", "1".repeat(32), List.of("P1", "P2"), 0));
        driver.setReady("P1", true); driver.setReady("P2", true);
        var effects = new MvpPaperEffects();
        accept(effects, driver.snapshot().orElseThrow());
        boolean found = false;
        for (int tick = 0; tick < 50 && !found; tick++) {
            driver.submit("P1", new GameInput.Move(1, 0)); driver.step();
            var game = driver.snapshot().orElseThrow();
            accept(effects, game);
            found = effects.active(game.tick() * TICK).stream()
                    .anyMatch(mark -> mark.kind() == MvpPaperEffects.Kind.GOLD_PICKUP && "P1".equals(mark.playerId()));
        }
        check(found, "Touching the real server gold pickup starts its collector's sparkle");
        var rig = MvpItemsTest.started(42, false);
        var offer = MvpItemsTest.game(rig).itemOffers().stream().filter(o -> "P1".equals(o.ownerPlayerId())).findFirst().orElseThrow();
        MvpItemsTest.moveTo(rig, "P1", offer.x(), offer.y());
        effects.reset(); accept(effects, MvpItemsTest.game(rig));
        rig.driver().submit("P1", new GameInput.Interact()); rig.driver().step();
        var game = MvpItemsTest.game(rig); accept(effects, game);
        check(count(effects, MvpPaperEffects.Kind.ITEM_PICKUP, game.tick() * TICK) == 1,
                "A real E acquisition starts one item animation");
    }

    private static void actualShield() {
        var rig = MvpItemsTest.acquired(MvpItemCatalog.Item.LAST_BANDAGE);
        MvpItemsTest.travel(rig, MvpDungeonMap.Direction.LEFT);
        MvpItemsTest.travel(rig, MvpDungeonMap.Direction.LEFT);
        var effects = new MvpPaperEffects();
        accept(effects, MvpItemsTest.game(rig));
        boolean blocked = false;
        for (int tick = 0; tick < 100 && !blocked; tick++) {
            var game = MvpItemsTest.game(rig);
            var enemy = game.monsters().getFirst();
            var old = MvpItemsTest.player(rig, "P1");
            rig.driver().submit("P1", new GameInput.Move(Integer.signum(enemy.x() - old.x() - 14),
                    Integer.signum(enemy.y() - old.y() - 14)));
            rig.driver().step();
            var next = MvpItemsTest.game(rig); accept(effects, next);
            if (old.shield() > MvpItemsTest.player(rig, "P1").shield()) {
                blocked = true;
                check(MvpItemsTest.player(rig, "P1").hp() == old.hp(), "The real shield absorbs damage without HP loss");
                check(count(effects, MvpPaperEffects.Kind.SHIELD_BREAK, next.tick() * TICK) == 1,
                        "Real absorption starts the new shield-fragment animation");
            }
        }
        check(blocked, "The real enemy consumes the player's shield");
    }

    private static void check(boolean condition, String reason) { if (!condition) { throw new AssertionError(reason); } }
}
