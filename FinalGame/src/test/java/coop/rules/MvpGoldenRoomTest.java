import java.util.List;
import java.util.ArrayDeque;
import java.util.HashMap;

/** 기본 랜덤 던전의 실제 문 이동으로 황금방 생성·개인 선택·재방문을 확인한다. */
public final class MvpGoldenRoomTest {
    private MvpGoldenRoomTest() { }

    public static void main(String[] args) {
        long seed = safeSeed();
        var rig = started(seed);
        check(MvpItemsTest.game(rig).itemOffers().isEmpty(), "The starting room has no golden-room rewards");
        enter(rig, "GOLD");
        var offers = MvpItemsTest.game(rig).itemOffers();
        check(offers.size() == 6, "The default random dungeon must spawn six golden-room offers");
        for (String player : List.of("P1", "P2")) {
            var choices = offers.stream().filter(o -> player.equals(o.ownerPlayerId())).toList();
            check(choices.size() == 3 && choices.stream().allMatch(o -> o.price() == 0),
                    "Each player receives three free personal choices");
        }
        check(MvpItemsTest.game(rig).monsters().isEmpty(), "The golden room stays safe");

        var sameSeed = started(seed);
        enter(sameSeed, "GOLD");
        check(MvpItemsTest.game(sameSeed).itemOffers().equals(offers), "The same match seed produces the same choices");

        var first = offers.stream().filter(o -> "P1".equals(o.ownerPlayerId())).findFirst().orElseThrow();
        MvpItemsTest.moveTo(rig, "P2", first.x(), first.y());
        rig.driver().submit("P2", new GameInput.Interact());
        rig.driver().step();
        check(rig.driver().lastRejections().contains(GameModule.GameError.ITEM_UNAVAILABLE)
                && MvpItemsTest.game(rig).itemOffers().equals(offers), "A teammate cannot take another player's choice");

        MvpItemsTest.moveTo(rig, "P1", first.x(), first.y());
        rig.driver().submit("P1", new GameInput.Interact());
        rig.driver().submit("P1", new GameInput.Interact());
        var events = rig.driver().step();
        check(events.stream().filter(GameDomainEvent.ItemAcquired.class::isInstance).count() == 1
                && MvpItemsTest.player(rig, "P1").items().contains(first.itemId()), "Duplicate E grants exactly one item");
        var remaining = MvpItemsTest.game(rig).itemOffers();
        check(remaining.size() == 3 && remaining.stream().allMatch(o -> "P2".equals(o.ownerPlayerId())),
                "Choosing removes only that player's other two candidates");
        enter(rig, "START"); enter(rig, "GOLD");
        check(MvpItemsTest.game(rig).itemOffers().equals(remaining), "Revisiting preserves the teammate's unclaimed choices");
        MvpItemsTest.pick(rig, "P2", remaining.getFirst());
        check(MvpItemsTest.game(rig).itemOffers().isEmpty() && MvpItemsTest.player(rig, "P2").items().size() == 1,
                "The other player can claim one independent reward");
        enter(rig, "START"); enter(rig, "GOLD");
        check(MvpItemsTest.game(rig).itemOffers().isEmpty(), "A fully claimed room cannot respawn rewards");
        enter(rig, "START"); enter(rig, "SHOP");
        check(MvpItemsTest.game(rig).itemOffers().isEmpty(), "The default potion shop does not gain v9 upgrade stock");
        var fresh = started(seed); enter(fresh, "GOLD");
        check(MvpItemsTest.game(fresh).itemOffers().equals(offers), "A new match starts with fresh choices");
        System.out.println("PASS: default golden-room spawning, deterministic offers, personal ownership, one claim, revisits and fresh matches");
    }

    static MvpItemsTest.Rig started(long seed) {
        var module = MvpGameModule.randomRooms();
        var setup = MvpGameModule.RANDOM_PLAN.setup("R1", "%032x".formatted(seed), List.of("P1", "P2"), 0);
        var driver = new GameModuleDriver<>(module, setup);
        driver.setReady("P1", true); driver.setReady("P2", true);
        return new MvpItemsTest.Rig(module, driver);
    }

    static void enter(MvpItemsTest.Rig rig, String target) {
        var view = MvpDungeonView.from(MvpItemsTest.game(rig));
        var parents = new HashMap<String, String>();
        var queue = new ArrayDeque<String>();
        String start = view.currentRoomId(); parents.put(start, start); queue.add(start);
        while (!parents.containsKey(target)) {
            String room = queue.removeFirst();
            for (String next : view.room(room).exits().values()) {
                if (parents.putIfAbsent(next, room) == null) { queue.addLast(next); }
            }
        }
        var route = new ArrayDeque<String>();
        for (String room = target; !room.equals(start); room = parents.get(room)) { route.addFirst(room); }
        for (String next : route) {
            var current = MvpDungeonView.from(MvpItemsTest.game(rig));
            var direction = current.doors().stream().filter(d -> d.targetRoomId().equals(next)).findFirst().orElseThrow().direction();
            MvpItemsTest.travel(rig, direction);
            if (!MvpItemsTest.game(rig).monsters().isEmpty()) { MvpDungeonTest.fight(rig.driver()); }
        }
    }

    static long safeSeed() {
        for (long seed = 1; seed <= 4096; seed++) {
            var layout = MvpDungeonMap.generate(1, seed);
            if (layout.cell("GOLD").parent() == 1
                    && layout.cell("FIGHT_1").templateId().equals("NYANG_CROSSFIRE")) { return seed; }
        }
        throw new AssertionError("No safe shared special-room branch found");
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
    }
}
