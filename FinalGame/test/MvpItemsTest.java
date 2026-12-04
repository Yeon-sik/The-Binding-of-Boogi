import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** 기획 수치와 실제 문 이동·E 획득·전투를 검사한다. 소켓이나 상태 덮어쓰기는 사용하지 않는다. */
public final class MvpItemsTest {
    private static final Map<MvpItemCatalog.Item, Long> SEEDS = new EnumMap<>(MvpItemCatalog.Item.class);
    record Rig(MvpGameModule module, GameModuleDriver<MvpGameModule.State> driver) { }
    private MvpItemsTest() { }

    public static void main(String[] args) {
        int drops = 0;
        var seen = new java.util.HashSet<String>();
        for (long i = 0; i < 10000; i++) {
            long seed = i * 0x9E3779B97F4A7C15L;
            var boss = MvpLoot.roll(seed, true, MvpItemCatalog.all());
            check(boss != null && boss == MvpLoot.roll(seed, true, MvpItemCatalog.all()), "deterministic boss loot");
            seen.add(boss.id);
            if (MvpLoot.roll(seed, false, MvpItemCatalog.all()) != null) { drops++; }
        }
        check(drops > 420 && drops < 580 && seen.size() == 20, "normal drop rate and all 20 obtainable items");
        catalog();
        findSeeds();
        personalChoice();
        allAcquisitions();
        lunchAndShop();
        specialProjectiles();
        companionAndRevive();
        carryOver();
        System.out.println("ALL ITEM TESTS PASSED: twenty definitions, personal choices, shop, stats, special shots, companion, revival and stage carryover");
    }

    private static void catalog() {
        check(MvpItemCatalog.all().size() == 20, "Exactly twenty authored items");
        var inventory = new MvpRunItems();
        for (var item : MvpItemCatalog.Item.values()) { inventory.acquire(item); }
        var stats = inventory.stats();
        check(stats.maxHp() == 140 && stats.damage() == 32 && Math.abs(stats.attackRate() - 1.48) < 0.001,
                "Health, damage and attack-rate bonuses match the design sheet");
        check(Math.abs(stats.moveSpeed() - 20.48) < 0.001 && stats.range() == 832 && stats.shotSpeed() == 27.5,
                "Movement, range and projectile speed combine additively");
        check(stats.critChance() == 10 && stats.doubleShot() && stats.piercing() && stats.returning() && stats.companion(),
                "All special effects can coexist");
        check(!inventory.canAcquire(MvpItemCatalog.Item.RED_PEN) && inventory.canAcquire(MvpItemCatalog.Item.STALE_LUNCH),
                "Permanent upgrades do not stack and lunch remains reusable");
        check(inventory.blockDamage() && !inventory.blockDamage(), "A bandage blocks exactly one hit");
        check(inventory.revive() && !inventory.revive() && !inventory.canAcquire(MvpItemCatalog.Item.UNDO_KEY),
                "The undo item is consumed once per run");
        for (int stage = 0; stage < 2; stage++) {
            inventory.beginStage();
            check(inventory.roomHeal() == 20 && inventory.roomHeal() == 20 && inventory.roomHeal() == 20
                    && inventory.roomHeal() == 0, "Prescription healing is capped at three uses per stage");
        }
    }

    private static void findSeeds() {
        for (long seed = 1; seed <= 256 && SEEDS.size() < 19; seed++) {
            var rig = started(seed, false);
            for (var offer : game(rig).itemOffers()) {
                if ("P1".equals(offer.ownerPlayerId())) { SEEDS.putIfAbsent(MvpItemCatalog.find(offer.itemId()), seed); }
            }
        }
        check(SEEDS.size() == 19, "Every permanent item is reachable through real golden-room choices");
    }

    private static void personalChoice() {
        var rig = started(17, false);
        var initial = game(rig).itemOffers();
        check(initial.size() == 6 && initial.stream().filter(o -> "P1".equals(o.ownerPlayerId())).count() == 3,
                "Both players receive three personal choices");
        var first = initial.stream().filter(o -> "P1".equals(o.ownerPlayerId())).findFirst().orElseThrow();
        moveTo(rig, "P2", first.x(), first.y());
        rig.driver.submit("P2", new GameInput.Interact()); rig.driver.step();
        check(rig.driver.lastRejections().contains(GameModule.GameError.ITEM_UNAVAILABLE)
                && game(rig).itemOffers().equals(initial), "A teammate cannot consume another player's offer");
        moveTo(rig, "P1", first.x(), first.y());
        rig.driver.submit("P1", new GameInput.Interact()); rig.driver.submit("P1", new GameInput.Interact());
        var events = rig.driver.step();
        check(events.stream().filter(GameDomainEvent.ItemAcquired.class::isInstance).count() == 1
                && game(rig).itemOffers().size() == 3 && player(rig, "P1").items().size() == 1,
                "Repeated E grants one item and removes only that player's other choices");
        var remaining = game(rig).itemOffers();
        travel(rig, MvpDungeonMap.Direction.LEFT); travel(rig, MvpDungeonMap.Direction.RIGHT);
        check(game(rig).itemOffers().equals(remaining), "Revisits preserve claims and offer IDs");
        var second = remaining.getFirst();
        pick(rig, "P2", second);
        check(game(rig).itemOffers().isEmpty() && player(rig, "P2").items().size() == 1,
                "Each player can claim one reward independently");
    }

    private static void allAcquisitions() {
        for (var item : MvpItemCatalog.Item.values()) {
            if (item == MvpItemCatalog.Item.STALE_LUNCH) { continue; }
            var rig = acquired(item);
            int maximum = switch (item) { case ATTENDANCE_SLIP -> 120; case WORN_JACKET -> 140; case BROKEN_CLOCK -> 80; default -> 100; };
            check(player(rig, "P1").maxHp() == maximum && player(rig, "P1").hp() == maximum,
                    "Actual acquisition applies health gain or reduction for " + item.id);
            check(player(rig, "P1").items().contains(item.id) && player(rig, "P2").items().isEmpty(),
                    "Item ownership is personal: " + item.id);
        }
    }

    private static void lunchAndShop() {
        Rig rig = null;
        GameSnapshot.ItemOffer lunch = null;
        for (long seed = 1; seed <= 64; seed++) {
            var candidate = started(seed, true);
            travel(candidate, MvpDungeonMap.Direction.LEFT); travel(candidate, MvpDungeonMap.Direction.DOWN);
            var found = game(candidate).itemOffers().stream().filter(o -> o.itemId().equals("stale-lunch")).findFirst();
            if (found.isPresent()) { rig = candidate; lunch = found.get(); break; }
        }
        check(rig != null && lunch != null, "The ordinary shop pool includes lunch");
        moveTo(rig, "P1", lunch.x(), lunch.y());
        rig.driver.submit("P1", new GameInput.Interact()); rig.driver.step();
        check(player(rig, "P1").gold() == 10 && rig.driver.lastRejections().contains(GameModule.GameError.ITEM_UNAVAILABLE),
                "A full-health lunch purchase does not spend gold or consume stock");
        travel(rig, MvpDungeonMap.Direction.UP); travel(rig, MvpDungeonMap.Direction.LEFT);
        for (int i = 0; i < 100 && player(rig, "P1").hp() == 100; i++) { approachMonster(rig); }
        check(player(rig, "P1").hp() < 100, "The player can take real enemy damage before using a heal");
        MvpDungeonTest.fight(rig.driver);
        check(player(rig, "P1").gold() == 15 && player(rig, "P2").gold() == 5,
                "Clearing a combat room rewards both survivors");
        travel(rig, MvpDungeonMap.Direction.RIGHT); travel(rig, MvpDungeonMap.Direction.DOWN);
        moveTo(rig, "P1", lunch.x(), lunch.y());
        int hp = player(rig, "P1").hp();
        var receipt = pick(rig, "P1", lunch);
        check(player(rig, "P1").hp() == Math.min(100, hp + 40) && player(rig, "P1").gold() == 5
                && receipt.paidGold() == 10, "Lunch heals and charges gold atomically");
        check(game(rig).itemOffers().stream().noneMatch(o -> o.entityId().equals(receipt.sourceId())), "Purchased stock is sold out");
    }

    private static void specialProjectiles() {
        var twin = bossWith(MvpItemCatalog.Item.PHOTOCOPIER);
        fire(twin);
        var shots = friendly(twin);
        check(shots.size() == 2 && shots.get(0).x() == shots.get(1).x() && Math.abs(shots.get(0).y() - shots.get(1).y()) == 16,
                "The photocopier fires parallel notes rather than a spread");
        for (int i = 0; i < 40 && !friendly(twin).isEmpty(); i++) { twin.driver.step(); }
        check(boss(twin).hp() == 374, "Both notes deal thirteen damage to the real boss: " + boss(twin));

        var pierce = bossWith(MvpItemCatalog.Item.STAPLER);
        fire(pierce);
        for (int i = 0; i < 40 && boss(pierce).hp() == 400; i++) { pierce.driver.step(); }
        check(boss(pierce).hp() == 380 && !friendly(pierce).isEmpty(), "A piercing note continues past its first target");
        for (int i = 0; i < 3; i++) { pierce.driver.step(); }
        check(boss(pierce).hp() == 380, "Overlapping a target on later ticks does not hit it repeatedly");

        var returning = bossWith(MvpItemCatalog.Item.PAPER_PLANE);
        fire(returning);
        boolean reversed = false;
        int lastX = friendly(returning).getFirst().x();
        for (int i = 0; i < 85 && !friendly(returning).isEmpty(); i++) {
            returning.driver.step();
            if (!friendly(returning).isEmpty()) {
                int x = friendly(returning).getFirst().x(); reversed |= x < lastX; lastX = x;
            }
        }
        check(reversed && friendly(returning).isEmpty() && boss(returning).hp() == 370,
                "The same note returns, deals half damage on the return leg and expires at its origin");
    }

    private static void companionAndRevive() {
        var companion = bossWith(MvpItemCatalog.Item.NAMELESS_TEAMMATE);
        for (int i = 0; i < 90 && boss(companion).hp() == 400; i++) { companion.driver.step(); }
        check(boss(companion).hp() == 392, "The companion attacks without player attack input for forty percent damage");

        var revive = bossWith(MvpItemCatalog.Item.UNDO_KEY);
        fire(revive); for (int i = 0; i < 8; i++) { revive.driver.step(); } fire(revive);
        for (int i = 0; i < 35 && boss(revive).hp() == 400; i++) { revive.driver.step(); }
        String originalId = boss(revive).entityId();
        var events = new ArrayList<GameDomainEvent>();
        for (int i = 0; i < 350 && events.stream().noneMatch(GameDomainEvent.DungeonRoomReset.class::isInstance); i++) {
            var enemy = boss(revive); var player = player(revive, "P1");
            revive.driver.submit("P1", new GameInput.Move(Integer.signum(enemy.x() - player.x() - 14), Integer.signum(enemy.y() - player.y() - 14)));
            events.addAll(revive.driver.step());
        }
        check(events.stream().filter(GameDomainEvent.DungeonRoomReset.class::isInstance).count() == 1
                && player(revive, "P1").hp() == 40 && !player(revive, "P1").items().contains("undo-key"),
                "A real lethal hit consumes undo once and restores forty health");
        check(!boss(revive).entityId().equals(originalId) && boss(revive).hp() == 400 && game(revive).bullets().isEmpty()
                && game(revive).phase() == GameSnapshot.Phase.RUNNING
                && events.stream().noneMatch(e -> e instanceof GameDomainEvent.PlayerDown down && down.playerId().equals("P1")),
                "Room reset has fresh enemy IDs, full enemy health, no old shots and no false player-down event");
        MvpDungeonTest.fight(revive.driver);
        check(game(revive).monsters().isEmpty() && revive.driver.rewards().stream().noneMatch(r -> r.playerId().equals("P1")),
                "restarting the boss room by reviving cannot restore flawless eligibility");
    }

    private static void carryOver() {
        var rig = bossWith(MvpItemCatalog.Item.RED_PEN);
        MvpDungeonTest.fight(rig.driver);
        MvpStageExitTest.useExit(rig.driver, "P1");
        for (int i = 0; i < 40; i++) { rig.driver.step(); }
        check(game(rig).stageId() == 2 && player(rig, "P1").items().contains("red-pen"), "Items survive stage descent");
        travel(rig, MvpDungeonMap.Direction.RIGHT);
        check(game(rig).itemOffers().size() == 6 && game(rig).itemOffers().stream().noneMatch(o ->
                "P1".equals(o.ownerPlayerId()) && o.itemId().equals("red-pen")), "The next floor has new choices excluding owned passives");
    }

    static Rig acquired(MvpItemCatalog.Item item) {
        if (SEEDS.isEmpty()) { findSeeds(); }
        var rig = started(SEEDS.get(item), false);
        var offer = game(rig).itemOffers().stream().filter(o -> "P1".equals(o.ownerPlayerId()) && o.itemId().equals(item.id)).findFirst().orElseThrow();
        pick(rig, "P1", offer); return rig;
    }

    static Rig bossWith(MvpItemCatalog.Item item) {
        var rig = acquired(item);
        travel(rig, MvpDungeonMap.Direction.LEFT); travel(rig, MvpDungeonMap.Direction.LEFT);
        MvpDungeonTest.fight(rig.driver); travel(rig, MvpDungeonMap.Direction.DOWN);
        moveTo(rig, "P1", 62, boss(rig).y());
        moveTo(rig, "P2", player(rig, "P2").x() + 14, boss(rig).y());
        moveTo(rig, "P1", 62, boss(rig).y());
        return rig;
    }

    static Rig started(long seed, boolean coin) {
        var module = MvpGameModule.itemPractice();
        var driver = new GameModuleDriver<>(module, MvpGameModule.ITEM_PLAN.setup("R1", "%032x".formatted(seed), List.of("P1", "P2"), 0));
        driver.setReady("P1", true); driver.setReady("P2", true);
        var rig = new Rig(module, driver);
        if (coin) { moveTo(rig, "P1", 240, 114); }
        travel(rig, MvpDungeonMap.Direction.RIGHT); return rig;
    }

    static void travel(Rig rig, MvpDungeonMap.Direction direction) { MvpDungeonTest.travel(rig.module, rig.driver, direction); }
    static GameSnapshot game(Rig rig) { return rig.driver.snapshot().orElseThrow(); }
    static GameSnapshot.Player player(Rig rig, String id) { return game(rig).players().stream().filter(p -> p.playerId().equals(id)).findFirst().orElseThrow(); }
    static GameSnapshot.Monster boss(Rig rig) { return game(rig).monsters().getFirst(); }
    static List<GameSnapshot.Bullet> friendly(Rig rig) { return game(rig).bullets().stream().filter(b -> b.ownerId().equals("P1")).toList(); }
    static void fire(Rig rig) { rig.driver.submit("P1", new GameInput.Attack(1, 0)); rig.driver.step(); }

    static GameDomainEvent.ItemAcquired pick(Rig rig, String actor, GameSnapshot.ItemOffer offer) {
        moveTo(rig, actor, offer.x(), offer.y());
        rig.driver.submit(actor, new GameInput.Interact());
        return rig.driver.step().stream().filter(GameDomainEvent.ItemAcquired.class::isInstance)
                .map(GameDomainEvent.ItemAcquired.class::cast).findFirst().orElseThrow(() -> new AssertionError("Item was not acquired: " + offer));
    }

    static void moveTo(Rig rig, String actor, int x, int y) {
        for (int i = 0; i < 100; i++) {
            var player = player(rig, actor);
            int dx = x - player.x() - 14, dy = y - player.y() - 14;
            if (Math.abs(dx) <= 9 && Math.abs(dy) <= 9) { break; }
            rig.driver.submit(actor, new GameInput.Move(Math.abs(dx) > 9 ? Integer.signum(dx) : 0, Math.abs(dy) > 9 ? Integer.signum(dy) : 0));
            rig.driver.step();
        }
        rig.driver.submit(actor, new GameInput.Move(0, 0));
        for (int i = 0; i < 3; i++) { rig.driver.step(); }
    }

    private static void approachMonster(Rig rig) {
        var enemy = boss(rig); var player = player(rig, "P1");
        rig.driver.submit("P1", new GameInput.Move(Integer.signum(enemy.x() - player.x() - 14), Integer.signum(enemy.y() - player.y() - 14)));
        rig.driver.step();
    }
    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
