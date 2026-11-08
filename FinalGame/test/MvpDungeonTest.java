import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 고정 일반방·보스방의 실제 이동과 전투 검사. 게임 상태를 직접 바꾸지 않는다. */
public final class MvpDungeonTest {
    private MvpDungeonTest() { }

    public static void main(String[] args) {
        fixedLayout();
        lockedAndMissingDoors();
        revisitAndRoomReset();
        simultaneousDoors();
        bossesAndStages();
        cancellationAndIsolation();
        System.out.println("ALL MVP DUNGEON TESTS PASSED: 6 groups (fixed map, no server)");
    }

    private static void fixedLayout() {
        var module = MvpGameModule.fixedRooms();
        var driver = started(module);
        MvpDungeonView map = view(module, driver);
        check(map.rooms().size() == 4 && map.currentRoomId().equals("FIGHT_1") && map.roomVisit() == 1, "Four fixed rooms, first visit");
        check(map.rooms().stream().filter(room -> room.kind() == MvpDungeonMap.Kind.BOSS).count() == 1,
                "Only normal rooms and one boss room");
        for (MvpDungeonMap.Room room : MvpDungeonMap.ROOMS) {
            room.exits().forEach((direction, target) -> {
                check(MvpDungeonMap.room(target).exits().values().contains(room.id()), "Every fixed connection can be traversed back");
                check(MvpDungeonMap.room(target).mapX() == room.mapX() + direction.dx
                        && MvpDungeonMap.room(target).mapY() == room.mapY() + direction.dy, "Map and door directions agree");
            });
        }
        expectUnsupported(() -> map.rooms().clear());
        expectUnsupported(() -> map.doors().clear());
        expectUnsupported(() -> MvpDungeonMap.ROOMS.getFirst().exits().clear());
        pass("fixed reciprocal layout, room kinds and immutable metadata");
    }

    private static void lockedAndMissingDoors() {
        var module = MvpGameModule.fixedRooms();
        var driver = started(module);
        for (int i = 0; i < 6; i++) { move(driver, "P1", 0, 1); }
        for (int i = 0; i < 45; i++) { move(driver, "P1", 1, 0); }
        check(view(module, driver).roomVisit() == 1 && view(module, driver).doors().stream().noneMatch(MvpDungeonView.Door::open),
                "Touching the east door during combat cannot enter");
        List<GameDomainEvent> events = fight(driver);
        check(events.stream().noneMatch(GameDomainEvent.StageCleared.class::isInstance)
                && game(driver).phase() == GameSnapshot.Phase.RUNNING && view(module, driver).currentRoom().cleared(),
                "Normal-room clear opens doors without ending the stage");
        check(view(module, driver).doors().stream().allMatch(MvpDungeonView.Door::open), "Door opens after the last kill");
        for (int i = 0; i < 40; i++) { move(driver, "P1", 0, -1); }
        check(view(module, driver).roomVisit() == 1, "There is no door in the north wall of room one");
        for (int i = 0; i < 40; i++) { move(driver, "P1", 1, 0); }
        check(view(module, driver).roomVisit() == 1, "An open east exit requires alignment with its opening");
        pass("locked doors, normal-room clear, missing exits and doorway alignment");
    }

    private static void revisitAndRoomReset() {
        var module = MvpGameModule.fixedRooms();
        var driver = started(module);
        fight(driver);
        MvpDungeonView first = view(module, driver);
        travel(module, driver, MvpDungeonMap.Direction.RIGHT);
        check(view(module, driver).currentRoomId().equals("FIGHT_2") && game(driver).stageId() == 1, "Room changes within a stage");
        GameSnapshot entry = game(driver);
        driver.step();
        check(game(driver).players().equals(entry.players()) && game(driver).bullets().isEmpty(), "Door entry clears held movement and old bullets");
        fight(driver);
        travel(module, driver, MvpDungeonMap.Direction.DOWN);
        check(view(module, driver).currentRoomId().equals("FIGHT_3"), "Explore a branch normal room");
        fight(driver);
        int hp = player(game(driver), "P1").hp();
        long visit = view(module, driver).roomVisit();
        List<GameDomainEvent> returned = travel(module, driver, MvpDungeonMap.Direction.UP);
        check(view(module, driver).currentRoomId().equals("FIGHT_2") && view(module, driver).roomVisit() == visit + 1,
                "Returning to the same ID gets a new visit number");
        check(game(driver).monsters().isEmpty() && returned.stream().noneMatch(GameDomainEvent.MonsterSpawned.class::isInstance),
                "Revisited cleared room does not respawn monsters");
        check(player(game(driver), "P1").hp() == hp && view(module, driver).currentRoom().cleared(), "Revisit preserves health and room-clear state");
        check(first.roomVisit() == 1 && first.rooms().stream().filter(MvpDungeonView.Room::visited).count() == 1,
                "Published map does not mutate while exploring");
        pass("branch exploration, revisit state, health and transition input reset");
    }

    private static void simultaneousDoors() {
        var module = MvpGameModule.fixedRooms();
        var driver = started(module);
        fight(driver); travel(module, driver, MvpDungeonMap.Direction.RIGHT); fight(driver);
        align(driver, "P1", true, 196);
        while (player(game(driver), "P1").x() < 676) { move(driver, "P1", 1, 0); }
        move(driver, "P1", 0, 0);
        align(driver, "P2", false, 346);
        while (player(game(driver), "P2").y() < 376) { move(driver, "P2", 0, 1); }
        move(driver, "P2", 0, 0);
        long before = view(module, driver).roomVisit();
        driver.submit("P1", new GameInput.Move(1, 0));
        driver.submit("P2", new GameInput.Move(0, 1));
        driver.step();
        check(view(module, driver).roomVisit() == before + 1 && view(module, driver).currentRoomId().equals("BOSS"),
                "Fixed participant order picks one door, not two transitions");
        check(game(driver).players().stream().allMatch(player -> player.x() == 48), "Both players enter the same destination");
        pass("simultaneous distinct exits cause a single shared transition");
    }

    private static void bossesAndStages() {
        var module = MvpGameModule.fixedRooms();
        var driver = started(module);
        Set<String> monsters = new HashSet<>();
        for (int stage = 1; stage <= 2; stage++) {
            for (int room = 0; room < 3; room++) {
                GameSnapshot.Monster monster = game(driver).monsters().getFirst();
                check(monsters.add(monster.entityId()), "Monster IDs are unique across rooms and stages");
                check(monster.hp() == 40 && monster.kindId().equals("chaser"), "Boss placeholder uses normal enemy stats and kind");
                List<GameDomainEvent> events = fight(driver);
                if (room < 2) {
                    check(events.stream().noneMatch(GameDomainEvent.StageCleared.class::isInstance), "Normal rooms do not clear a stage");
                    travel(module, driver, MvpDungeonMap.Direction.RIGHT);
                } else {
                    check(view(module, driver).currentRoom().kind() == MvpDungeonMap.Kind.BOSS
                            && events.stream().filter(GameDomainEvent.StageCleared.class::isInstance).count() == 1,
                            "Only killing the boss-room placeholder clears a stage");
                }
            }
            if (stage == 1) {
                for (int i = 0; i < 39; i++) { driver.step(); }
                check(game(driver).phase() == GameSnapshot.Phase.TRANSITION, "Keep forty-tick stage pause");
                driver.step();
                check(game(driver).stageId() == 2 && view(module, driver).currentRoomId().equals("FIGHT_1")
                        && view(module, driver).rooms().stream().filter(MvpDungeonView.Room::visited).count() == 1,
                        "New stage returns to the first fixed room with a fresh room map");
            }
        }
        check(game(driver).phase() == GameSnapshot.Phase.CLEARED && driver.step().isEmpty(), "Second boss ends the match exactly once");
        pass("placeholder bosses, optional branch, stage progression and global entity IDs");
    }

    private static void cancellationAndIsolation() {
        var module = MvpGameModule.fixedRooms();
        var first = started(module);
        var second = started(module);
        MvpDungeonView untouched = view(module, second);
        fight(first); travel(module, first, MvpDungeonMap.Direction.RIGHT);
        first.abort(GameModule.AbortReason.CONNECTION_LOST);
        check(first.abort(GameModule.AbortReason.PLAYER_LEFT).isEmpty()
                && view(module, first).doors().stream().noneMatch(MvpDungeonView.Door::open), "Aborted dungeon closes exits and cannot resume");
        check(view(module, second).equals(untouched), "Shared module keeps room maps isolated");
        pass("dungeon cancellation and independent match maps");
    }

    static List<GameDomainEvent> fight(GameModuleDriver<MvpGameModule.State> driver) {
        List<GameDomainEvent> events = new ArrayList<>();
        for (int i = 0; i < 300 && !game(driver).monsters().isEmpty() && game(driver).phase() == GameSnapshot.Phase.RUNNING; i++) {
            GameSnapshot.Player p = player(game(driver), "P1");
            GameSnapshot.Monster m = game(driver).monsters().getFirst();
            int dx = m.x() - p.x() - 14;
            int dy = m.y() - p.y() - 14;
            if (Math.abs(dx) >= Math.abs(dy)) {
                driver.submit("P1", new GameInput.Move(0, Math.abs(dy) > 8 ? Integer.signum(dy) : 0));
                driver.submit("P1", new GameInput.Attack(dx >= 0 ? 1 : -1, 0));
            } else {
                driver.submit("P1", new GameInput.Move(Math.abs(dx) > 8 ? Integer.signum(dx) : 0, 0));
                driver.submit("P1", new GameInput.Attack(0, dy >= 0 ? 1 : -1));
            }
            events.addAll(driver.step());
        }
        check(game(driver).monsters().isEmpty(), "Room can be cleared through actual projectiles");
        return List.copyOf(events);
    }

    static List<GameDomainEvent> travel(MvpGameModule module, GameModuleDriver<MvpGameModule.State> driver,
            MvpDungeonMap.Direction direction) {
        check(view(module, driver).doors().stream().anyMatch(door -> door.direction() == direction && door.open()), "Requested exit is open");
        List<GameDomainEvent> events = new ArrayList<>();
        long before = view(module, driver).roomVisit();
        for (int i = 0; i < 100 && view(module, driver).roomVisit() == before; i++) {
            GameSnapshot.Player p = player(game(driver), "P1");
            int offset = direction.dx != 0 ? 196 - p.y() : 346 - p.x();
            GameInput.Move move = Math.abs(offset) > 8
                    ? (direction.dx != 0 ? new GameInput.Move(0, Integer.signum(offset)) : new GameInput.Move(Integer.signum(offset), 0))
                    : new GameInput.Move(direction.dx, direction.dy);
            driver.submit("P1", move);
            events.addAll(driver.step());
        }
        check(view(module, driver).roomVisit() == before + 1, "Aligned movement traverses one open doorway");
        return List.copyOf(events);
    }

    private static void align(GameModuleDriver<MvpGameModule.State> driver, String id, boolean y, int target) {
        for (int i = 0; i < 50; i++) {
            int difference = target - (y ? player(game(driver), id).y() : player(game(driver), id).x());
            if (Math.abs(difference) <= 8) { move(driver, id, 0, 0); return; }
            move(driver, id, y ? 0 : Integer.signum(difference), y ? Integer.signum(difference) : 0);
        }
        throw new AssertionError("Could not align with a doorway");
    }

    private static void move(GameModuleDriver<MvpGameModule.State> driver, String id, int dx, int dy) {
        driver.submit(id, new GameInput.Move(dx, dy)); driver.step();
    }

    private static GameModuleDriver<MvpGameModule.State> started(MvpGameModule module) {
        var driver = new GameModuleDriver<>(module, MvpGameModule.DUNGEON_PLAN.setup("R1", "0".repeat(31) + "1", List.of("P1", "P2"), 0));
        driver.setReady("P1", true); driver.setReady("P2", true); return driver;
    }

    private static MvpDungeonView view(MvpGameModule module, GameModuleDriver<MvpGameModule.State> driver) {
        return driver.snapshot(module::dungeonSnapshot).orElseThrow();
    }

    private static GameSnapshot game(GameModuleDriver<?> driver) { return driver.snapshot().orElseThrow(); }
    private static GameSnapshot.Player player(GameSnapshot game, String id) { return game.players().stream().filter(p -> p.playerId().equals(id)).findFirst().orElseThrow(); }
    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
    private static void expectUnsupported(Runnable action) {
        try { action.run(); } catch (UnsupportedOperationException expected) { return; }
        throw new AssertionError("Mutable map data");
    }
    private static void pass(String message) { System.out.println("PASS " + message); }
}
