import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;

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
        randomLayouts();
        gridPlacement();
        doorInertia();
        roomTemplateCollision();
        nyangCombat();
        chickenWandering();
        spendMatchGold(false);
        spendMatchGold(true);
        stockAtFullHealth();
        chickenTurnsAtBlockers();
        sangchiMovement();
        sangchiRoom();
        System.out.println("ALL MVP DUNGEON TESTS PASSED: 16 groups (fixed and random maps, no server)");
    }

    private static void fixedLayout() {
        var module = MvpGameModule.fixedRooms();
        var driver = started(module);
        MvpDungeonView map = view(module, driver);
        check(map.rooms().size() == 4 && map.currentRoomId().equals("FIGHT_1") && map.roomVisit() == 1, "Four fixed rooms, first visit");
        check(map.rooms().stream().filter(room -> room.kind() == DungeonLayout.Kind.BOSS).count() == 1,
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
        check(returned.stream().noneMatch(GameDomainEvent.DungeonRoomDiscovered.class::isInstance),
                "Revisiting does not add to the discovery ledger");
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
                check(room < 2 ? monster.hp() == 40 && monster.kindId().equals("chaser")
                        : stage == 1 ? monster.hp() == MvpVscodeBossAttack.MAX_HP && monster.kindId().equals(MvpVscodeBossAttack.KIND_ID)
                        : monster.hp() == MvpClaudeBossAttack.MAX_HP && monster.kindId().equals(MvpClaudeBossAttack.KIND_ID),
                        "Normal enemies and the two stage bosses use their own stats");
                List<GameDomainEvent> events = fight(driver);
                if (room < 2) {
                    check(events.stream().noneMatch(GameDomainEvent.StageCleared.class::isInstance), "Normal rooms do not clear a stage");
                    travel(module, driver, MvpDungeonMap.Direction.RIGHT);
                } else {
                    check(view(module, driver).currentRoom().kind() == DungeonLayout.Kind.BOSS
                            && events.stream().noneMatch(GameDomainEvent.StageCleared.class::isInstance)
                            && game(driver).phase() == GameSnapshot.Phase.RUNNING,
                            "Killing the boss opens stairs and leaves the stage running");
                    check(MvpStageExitTest.useExit(driver, "P1").stream().filter(GameDomainEvent.StageCleared.class::isInstance).count() == 1,
                            "Entering the stairs clears the stage exactly once");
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
        check(game(driver).phase() == GameSnapshot.Phase.CLEARED && driver.step().isEmpty(), "The final boss exit ends the match exactly once");
        pass("VS Code and Claude bosses, optional branch, stage progression and global entity IDs");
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

    private static void randomLayouts() {
        Set<DungeonLayout> firstStageMaps = new HashSet<>();
        Set<MvpRoomTemplate> battleTemplates = new HashSet<>();
        for (int stage = 1; stage <= 2; stage++) {
            Set<Integer> sizes = new HashSet<>();
            for (long number = 1; number <= 2048; number++) {
                long seed = number * 0x9E3779B97F4A7C15L;
                DungeonLayout layout = MvpDungeonMap.generate(stage, seed);
                check(layout.equals(MvpDungeonMap.generate(stage, seed)), "Same seed and stage reproduce the map");
                sizes.add(layout.cells().size());
                if (stage == 1 && number <= 16) { firstStageMaps.add(layout); }
                List<MvpDungeonMap.Room> rooms = MvpDungeonMap.rooms(layout);
                for (DungeonLayout.Kind kind : List.of(DungeonLayout.Kind.START, DungeonLayout.Kind.SHOP,
                        DungeonLayout.Kind.GOLD, DungeonLayout.Kind.BOSS)) {
                    List<MvpDungeonMap.Room> matching = rooms.stream().filter(room -> room.kind() == kind).toList();
                    check(matching.size() == 1 && matching.getFirst().exits().size() == 1,
                            "Start, boss and optional special rooms each have one door");
                }
                DungeonLayout.Cell room = layout.cell("BOSS");
                int fights = 0;
                while (room.parent() != -1) {
                    room = layout.cells().get(room.parent());
                    if (room.kind() == DungeonLayout.Kind.NORMAL) { fights++; }
                }
                check(fights == stage + 1 && room.kind() == DungeonLayout.Kind.START, "Boss path has the planned number of fights");
                for (MvpDungeonMap.Room from : rooms) {
                    if (from.kind() == DungeonLayout.Kind.NORMAL) { battleTemplates.add(from.template()); }
                    for (var exit : from.exits().entrySet()) {
                        MvpDungeonMap.Room to = MvpDungeonMap.room(rooms, exit.getValue());
                        check(layout.connects(from.id(), to.id()) && to.exits().containsValue(from.id())
                                && to.mapX() - from.mapX() == exit.getKey().dx && to.mapY() - from.mapY() == exit.getKey().dy,
                                "Doors in both directions follow the generated coordinates");
                    }
                }
            }
            check(sizes.equals(stage == 1 ? Set.of(6, 7) : Set.of(8, 9)), "Both room counts occur on each stage");
        }
        check(firstStageMaps.size() > 1, "Different seeds change the map");
        check(battleTemplates.containsAll(List.of(MvpRoomTemplate.OPEN, MvpRoomTemplate.TWO_PILLARS,
                MvpRoomTemplate.CORNER_BLOCKS, MvpRoomTemplate.STONE_COURT)), "All combat templates appear across seeds");
        pass("4,096 deterministic stage layouts have the right sizes, boss routes, doors and room templates");
    }

    private static void gridPlacement() {
        var size = MvpRoomGrid.DUNGEON;
        check(size.width() == 798 && size.height() == 462, "Nineteen by eleven tiles define the enlarged room");
        var module = MvpGameModule.randomRooms();
        var driver = startedWithRightDoor(module, MvpRoomTemplate.TWO_PILLARS);
        var events = travel(module, driver, MvpDungeonMap.Direction.RIGHT);
        var template = view(module, driver).currentRoom().template();
        var monster = game(driver).monsters().getFirst();
        check(template.monsterSpawns().stream().anyMatch(tile -> tile.centerX() == monster.x() && tile.centerY() == monster.y())
                && events.contains(new GameDomainEvent.MonsterSpawned(1, monster.entityId(), monster.kindId(),
                        monster.x(), monster.y(), monster.maxHp())), "Server spawn and event use the template tile's center");
        for (var block : template.blocks()) {
            check(block.x() % MvpRoomGrid.TILE_SIZE == 0 && block.y() % MvpRoomGrid.TILE_SIZE == 0
                    && block.width() == MvpRoomGrid.TILE_SIZE && block.height() == MvpRoomGrid.TILE_SIZE,
                    "Each wall occupies its authored tile");
        }
        check(!template.blocksMovement(monster.x() - MvpGameRules.HIT_RADIUS, monster.y() - MvpGameRules.HIT_RADIUS,
                MvpGameRules.HIT_RADIUS * 2), "A monster spawn has room for its hitbox");
        pass("the expanded room shares grid tiles between wall collisions and monster spawn events");
    }

    private static void roomTemplateCollision() {
        var driver = enterFirstRoom(MvpRoomTemplate.TWO_PILLARS);
        MvpRoomTemplate template = MvpDungeonView.from(game(driver)).currentRoom().template();
        check(template == MvpRoomTemplate.TWO_PILLARS, "The assigned template reaches the current room");
        MvpRoomTemplate.Block pillar = template.blocks().getFirst();
        align(driver, "P1", true, pillar.y() + 8);
        for (int i = 0; i < 18; i++) { move(driver, "P1", 1, 0); }
        int playerRight = player(game(driver), "P1").x() + MvpGameRules.PLAYER_SIZE;
        check(playerRight <= pillar.x() && playerRight > pillar.x() - MvpGameRules.MOVE_SPEED,
                "Movement stops at the template pillar");
        driver.submit("P1", new GameInput.Attack(1, 0));
        driver.step();
        driver.step();
        check(game(driver).bullets().isEmpty(), "A projectile crossing the pillar is stopped");
        align(driver, "P1", true, MvpRoomGrid.DUNGEON.centerY() - MvpGameRules.PLAYER_SIZE / 2);
        for (int i = 0; i < 9; i++) { move(driver, "P1", 1, 0); }
        check(player(game(driver), "P1").x() > pillar.right(), "Players can go around the obstacle");
        check(Double.isFinite(template.shotContact(pillar.x() - 40, pillar.y() - 20, 120, 90))
                && !Double.isFinite(template.shotContact(pillar.x() - 40, pillar.y() - 20, 120, -20)),
                "The same pillar clips diagonal shots");
        check(!new MvpNyangAttack().tryStart(1, template, pillar.right() + 30, pillar.bottom() + 12,
                pillar.x() - 20, pillar.y() + 12), "A pillar blocks the cat's aim");
        pass("the assigned room template controls movement and projectile collision");
    }

    private static void doorInertia() {
        var module = MvpGameModule.randomRooms();
        var driver = startedWithRightDoor(module, MvpRoomTemplate.OPEN);
        var size = MvpRoomGrid.DUNGEON;
        align(driver, "P1", true, size.centerY() - MvpGameRules.PLAYER_SIZE / 2);
        int edge = size.width() - MvpGameRules.PLAYER_SIZE;
        // Two short taps from rest line up the next approach.
        for (int i = 0; i < 4; i++) { driver.step(); }
        for (int i = 0; i < 2; i++) {
            move(driver, "P1", 1, 0);
            move(driver, "P1", 0, 0);
            for (int j = 0; j < 3; j++) { driver.step(); }
        }
        for (int i = 0; i < 60 && player(game(driver), "P1").x() < edge - 6; i++) { move(driver, "P1", 1, 0); }
        GameSnapshot beforeCoast = game(driver);
        int gap = edge - player(beforeCoast, "P1").x();
        check(gap > 0 && gap <= 9 && beforeCoast.roomVisit().roomId().equals("START"),
                "Approach the open door at speed without crossing its edge, gap=" + gap + ", visit=" + beforeCoast.roomVisit());
        move(driver, "P1", 0, 0);
        for (int i = 0; i < 3; i++) { driver.step(); }
        check(player(game(driver), "P1").x() == edge && game(driver).roomVisit().roomId().equals("START"),
                "Coasting to the edge clamps movement but cannot trigger an open door");
        driver.submit("P2", new GameInput.Move(0, 1));
        move(driver, "P1", 1, 0);
        GameSnapshot entered = game(driver);
        check(entered.roomVisit().roomId().equals("FIGHT_1"), "An explicit move through the door still enters the next room");
        driver.step();
        check(game(driver).players().equals(entered.players()), "The new room starts with no carried velocity or held input");
        pass("an open door ignores drift and clears momentum when both players cross");
    }

    private static GameModuleDriver<MvpGameModule.State> enterFirstRoom(MvpRoomTemplate template) {
        var module = MvpGameModule.randomRooms();
        var driver = startedWithRightDoor(module, template);
        travel(module, driver, MvpDungeonMap.Direction.RIGHT);
        return driver;
    }

    private static GameModuleDriver<MvpGameModule.State> startedWithRightDoor(MvpGameModule module, MvpRoomTemplate template) {
        long seed = LongStream.range(1, 512).map(n -> n * 0x9E3779B97F4A7C15L).filter(n -> {
            List<MvpDungeonMap.Room> rooms = MvpDungeonMap.rooms(MvpDungeonMap.generate(1, n));
            return "FIGHT_1".equals(rooms.getFirst().exits().get(MvpDungeonMap.Direction.RIGHT))
                    && MvpDungeonMap.room(rooms, "FIGHT_1").template() == template;
        }).findFirst().orElseThrow();
        return startedRandom(module, seed);
    }

    private static GameModuleDriver<MvpGameModule.State> startedRandom(MvpGameModule module, long seed) {
        String match = "0".repeat(16) + HexFormat.of().toHexDigits(seed);
        var driver = new GameModuleDriver<>(module, MvpGameModule.RANDOM_PLAN.setup("R1", match, List.of("P1", "P2"), 0));
        driver.setReady("P1", true);
        driver.setReady("P2", true);
        return driver;
    }

    private static void nyangCombat() {
        var driver = enterFirstRoom(MvpRoomTemplate.OPEN);
        GameSnapshot.Monster entered = game(driver).monsters().getFirst();
        driver.step();
        GameSnapshot.Monster chasing = game(driver).monsters().getFirst();
        check(chasing.kindId().equals(MvpNyangAttack.KIND_ID) && chasing.x() < entered.x()
                && chasing.attack() == null, "The cat walks toward a player outside its range");
        for (int i = 0; i < 30 && game(driver).monsters().getFirst().attack() == null; i++) { move(driver, "P1", 1, 0); }

        GameSnapshot.Monster paused = game(driver).monsters().getFirst();
        check(new GameSnapshot.MonsterAttack(GameSnapshot.Facing.LEFT, 0).equals(paused.attack()),
                "The cat stops and faces its target at the start of the windup");
        int[] frames = {0, 0, 0, 1, 1, 1, 2, 2, 3, 3, 3};
        for (int elapsed = 1; elapsed < frames.length; elapsed++) {
            move(driver, "P1", 0, 0);
            GameSnapshot step = game(driver);
            GameSnapshot.Monster cat = step.monsters().getFirst();
            check(cat.x() == paused.x() && cat.y() == paused.y()
                    && new GameSnapshot.MonsterAttack(GameSnapshot.Facing.LEFT, frames[elapsed]).equals(cat.attack()),
                    "The cat stays still through every attack frame");
            check(step.bullets().size() == (elapsed < 6 ? 0 : 1), "One projectile first appears at the release frame");
            if (elapsed == 6) {
                GameSnapshot.Bullet shot = step.bullets().getFirst();
                check(shot.entityId().equals("B1") && shot.ownerId().equals(cat.entityId()) && shot.x() == cat.x()
                        && Math.abs(shot.y() - (cat.y() - 17.5)) <= 1 && shot.facing() == GameSnapshot.Facing.LEFT,
                        "The hostile shot spawns at the enlarged cat's mouth");
            }
        }
        driver.step();
        GameSnapshot.Monster resumed = game(driver).monsters().getFirst();
        check(resumed.attack() == null && resumed.x() < paused.x(), "Walking resumes as soon as recovery ends");
        for (int i = 0; i < 29; i++) {
            driver.step();
            check(game(driver).monsters().getFirst().attack() == null, "The cat walks during its cooldown");
        }
        check(player(game(driver), "P1").hp() == 6 - MvpNyangAttack.DAMAGE && player(game(driver), "P2").hp() == 6
                && game(driver).monsters().getFirst().hp() == 40, "The projectile hits one player and leaves the cat unharmed");

        driver.step();
        check(new GameSnapshot.MonsterAttack(GameSnapshot.Facing.LEFT, 0).equals(game(driver).monsters().getFirst().attack()),
                "The next attack starts when the cooldown elapses");
        for (int i = 0; i < 5; i++) { move(driver, "P1", 0, -1); }
        move(driver, "P1", 0, 0);
        check(game(driver).bullets().getFirst().entityId().equals("B2"), "The second attack fires one new projectile");
        for (int i = 0; i < 25; i++) { driver.step(); }
        check(player(game(driver), "P1").hp() == 6 - MvpNyangAttack.DAMAGE && player(game(driver), "P2").hp() == 6,
                "Moving out of the locked trajectory during the windup dodges the shot");
        var wallCat = new MvpNyangAttack();
        check(wallCat.tryStart(0, MvpRoomTemplate.OPEN, 180, 15, 250, 14) && wallCat.releasedAt(6).y() == 15,
                "The cat uses its center when the enlarged muzzle is beyond the top wall");
        pass("the cat approaches, stops for one timed shot, resumes walking, and can be dodged");
    }

    private static void chickenWandering() {
        var module = MvpGameModule.randomRooms();
        var idle = enterChickenRoom(module);
        var approaching = enterChickenRoom(module);
        int initialHealth = player(game(approaching), "P1").hp();
        Set<GameInput.Move> headings = new HashSet<>();
        for (int i = 0; i < 160; i++) {
            GameSnapshot.Monster before = game(idle).monsters().getFirst();
            GameSnapshot.Player player = player(game(approaching), "P1");
            int dx = before.x() - player.x() - MvpGameRules.PLAYER_SIZE / 2;
            int dy = before.y() - player.y() - MvpGameRules.PLAYER_SIZE / 2;
            move(approaching, "P1", Math.abs(dx) > 8 ? Integer.signum(dx) : 0, Math.abs(dy) > 8 ? Integer.signum(dy) : 0);
            idle.step();
            GameSnapshot.Monster after = game(idle).monsters().getFirst();
            check(after.equals(game(approaching).monsters().getFirst()), "The same chicken seed gives the same path with different player positions");
            check(game(idle).bullets().isEmpty() && game(approaching).bullets().isEmpty(), "Wandering does not fire projectiles");
            headings.add(new GameInput.Move(Integer.signum(after.x() - before.x()), Integer.signum(after.y() - before.y())));
        }
        check(headings.size() >= 3 && !headings.contains(new GameInput.Move(0, 0)), "The chicken keeps moving and changes directions");
        check(player(game(approaching), "P1").hp() < initialHealth, "Approaching the chicken causes contact damage");
        pass("the real chicken room wanders independently of player movement and deals contact damage");
    }

    private static GameModuleDriver<MvpGameModule.State> enterChickenRoom(MvpGameModule module) {
        var driver = startedWithRightDoor(module, MvpRoomTemplate.OPEN);
        travel(module, driver, MvpDungeonMap.Direction.RIGHT);
        fight(driver);
        MvpDungeonMap.Direction exit = view(module, driver).doors().stream()
                .filter(door -> door.targetRoomId().equals("FIGHT_2")).findFirst().orElseThrow().direction();
        travel(module, driver, exit);
        check(game(driver).monsters().getFirst().kindId().equals(MvpGameRules.CHICKEN), "The generated second fight uses the chicken AI");
        return driver;
    }

    private static void stockAtFullHealth() {
        var module = MvpGameModule.randomRooms();
        long seed = LongStream.range(1, 512).filter(n -> MvpDungeonMap.rooms(MvpDungeonMap.generate(1, n)).stream()
                .anyMatch(r -> r.id().equals("FIGHT_1") && r.template() == MvpRoomTemplate.OPEN && r.exits().containsValue("SHOP")))
                .findFirst().orElseThrow();
        var setup = MvpGameModule.RANDOM_PLAN.setup("R1", "0".repeat(16) + HexFormat.of().toHexDigits(seed), List.of("P1", "P2"), 0);
        var driver = new GameModuleDriver<>(module, setup);
        driver.setReady("P1", true); driver.setReady("P2", true);
        for (int i = 0; i < 15 && player(game(driver), "P1").gold() == 0; i++) { move(driver, "P1", 1, 0); }
        travelTo(module, driver, "FIGHT_1"); fight(driver); travelTo(module, driver, "SHOP");
        var before = player(game(driver), "P1");
        check(before.hp() == before.maxHp(), "collector arrives at full HP");
        driver.submit("P1", new GameInput.BuyPotion()); driver.step();
        driver.submit("P1", new GameInput.UsePotion()); driver.step();
        var stocked = player(game(driver), "P1");
        check(stocked.gold() == 0 && stocked.potions() == 1 && stocked.hp() == stocked.maxHp(), "full HP stock without waste");
        var fresh = new GameModuleDriver<>(module, setup);
        fresh.setReady("P1", true); fresh.setReady("P2", true);
        check(player(game(fresh), "P1").potions() == 0, "new match receives a fresh inventory");
    }

    private static void spendMatchGold(boolean inventory) {
        var module = MvpGameModule.randomRooms();
        long seed = LongStream.range(1, 512).filter(n -> {
            var rooms = MvpDungeonMap.rooms(MvpDungeonMap.generate(1, n));
            return rooms.stream().filter(room -> room.id().equals("FIGHT_2"))
                    .anyMatch(room -> room.template() == MvpRoomTemplate.OPEN && room.exits().containsValue("SHOP"));
        }).findFirst().orElseThrow();
        var matchId = "0".repeat(16) + HexFormat.of().toHexDigits(seed);
        var driver = new GameModuleDriver<>(module, MvpGameModule.RANDOM_PLAN.setup("R1", matchId, List.of("P1", "P2"), 0));
        driver.setReady("P1", true);
        driver.setReady("P2", true);
        for (int i = 0; i < 15 && player(game(driver), "P1").gold() == 0; i++) { move(driver, "P1", 1, 0); }
        check(player(game(driver), "P1").gold() == 10, "collector gets personal match gold");
        travelTo(module, driver, "FIGHT_1");
        fight(driver);
        travelTo(module, driver, "FIGHT_2");
        for (int i = 0; i < 80 && player(game(driver), "P1").hp() == MvpGameRules.PLAYER_HP; i++) {
            var fighter = player(game(driver), "P1");
            var monster = game(driver).monsters().getFirst();
            move(driver, "P1", Integer.signum(monster.x() - fighter.x() - 14), Integer.signum(monster.y() - fighter.y() - 14));
        }
        fight(driver);
        var injured = player(game(driver), "P1");
        check(injured.hp() > 0 && injured.hp() < injured.maxHp(), "actual chicken combat injures collector");
        GameInput buy = inventory ? new GameInput.BuyPotion() : new GameInput.BuyHeal();
        driver.submit("P1", buy);
        driver.step();
        check(player(game(driver), "P1").gold() == injured.gold()
                && player(game(driver), "P1").hp() == injured.hp(), "outside shop no gold is spent");
        travelTo(module, driver, "SHOP");
        driver.submit("P1", buy);
        driver.submit("P1", buy);
        driver.step();
        if (inventory) {
            var bought = player(game(driver), "P1");
            check(bought.gold() == 0 && bought.hp() == injured.hp() && bought.potions() == 1, "one paid dose saved");
            driver.submit("P2", new GameInput.UsePotion());
            driver.step();
            check(player(game(driver), "P2").potions() == 0 && player(game(driver), "P1").potions() == 1, "personal inventory");
            travelTo(module, driver, "FIGHT_2");
            driver.submit("P1", new GameInput.UsePotion());
            driver.submit("P1", new GameInput.UsePotion());
            driver.step();
            check(player(game(driver), "P1").potions() == 0, "one dose consumed outside the shop");
        }
        var healed = player(game(driver), "P1");
        check(healed.gold() == 0 && healed.hp() == Math.min(injured.maxHp(), injured.hp() + MvpGameModule.SHOP_HEAL),
                "shop heals once, spending the player's gold");
        check(player(game(driver), "P2").gold() == 0, "teammate balance stays separate");
        pass("in-game shop rejects out-of-room and duplicate spending, then heals the collector");
    }

    private static void travelTo(MvpGameModule module, GameModuleDriver<MvpGameModule.State> driver, String roomId) {
        var direction = view(module, driver).doors().stream().filter(door -> door.targetRoomId().equals(roomId))
                .findFirst().orElseThrow().direction();
        travel(module, driver, direction);
    }

    private static void chickenTurnsAtBlockers() {
        var movement = MvpWanderingMovement.chicken(1);
        MvpRoomTemplate open = MvpRoomTemplate.OPEN;
        MvpWanderingMovement.Step heading = movement.nextStep(0, open, 360, 210);
        Set<Long> runLengths = new HashSet<>();
        long lastTurn = 0;
        for (long tick = 1; tick <= 160; tick++) {
            MvpWanderingMovement.Step next = movement.nextStep(tick, open, 360, 210);
            if (!next.equals(heading)) {
                long length = tick - lastTurn;
                check(length >= 8 && length <= 22, "Unblocked run durations are within the configured range");
                runLengths.add(length);
                lastTurn = tick;
                heading = next;
            }
        }
        check(runLengths.size() > 1, "Runs have different lengths");

        double radius = MvpGameRules.HIT_RADIUS;
        var size = MvpRoomGrid.DUNGEON;
        double wallX = heading.dx() < 0 ? radius : size.width() - radius;
        double wallY = heading.dy() < 0 ? radius : size.height() - radius;
        MvpWanderingMovement.Step fromWall = movement.nextStep(161, open, wallX, wallY);
        check(!fromWall.equals(heading) && (fromWall.dx() != 0 || fromWall.dy() != 0)
                && wallX + fromWall.dx() >= radius && wallX + fromWall.dx() <= size.width() - radius
                && wallY + fromWall.dy() >= radius && wallY + fromWall.dy() <= size.height() - radius,
                "At a corner the chicken picks an in-bounds direction in the same tick");

        MvpRoomTemplate pillars = MvpRoomTemplate.TWO_PILLARS;
        MvpRoomTemplate.Block pillar = pillars.blocks().getFirst();
        double x = fromWall.dx() < 0 ? pillar.right() + radius : pillar.x() - radius;
        double y = pillar.y() + pillar.height() / 2.0;
        if (fromWall.dx() == 0) {
            x = pillar.x() + pillar.width() / 2.0;
            y = fromWall.dy() < 0 ? pillar.bottom() + radius : pillar.y() - radius;
        }
        MvpWanderingMovement.Step fromPillar = movement.nextStep(162, pillars, x, y);
        check(!fromPillar.equals(fromWall) && (fromPillar.dx() != 0 || fromPillar.dy() != 0)
                && !pillars.blocksMovement(x + fromPillar.dx() - radius, y + fromPillar.dy() - radius, radius * 2),
                "A pillar interrupts a newly selected direction before its timer expires");
        pass("chicken turns at random intervals and reroutes around walls and pillars");
    }

    private static void sangchiMovement() {
        var movement = new MvpSangchiMovement(1);
        MvpRoomTemplate open = MvpRoomTemplate.OPEN;
        Set<MvpWanderingMovement.Step> headings = new HashSet<>();
        for (long tick = 0; tick < 100; tick++) {
            var step = movement.nextStep(tick, open, 360, 210, null);
            check((step.dx() == 0) != (step.dy() == 0), "Sangchi wanders on one axis at a time");
            headings.add(step);
        }
        check(headings.size() >= 3, "Sangchi chooses multiple random cardinal headings");

        var right = MvpSangchiMovement.alignedDirection(open, 360, 210, 480, 222);
        var up = MvpSangchiMovement.alignedDirection(open, 360, 210, 368, 100);
        check(right == MvpDungeonMap.Direction.RIGHT && up == MvpDungeonMap.Direction.UP,
                "A player in a row or column can trigger a charge on that axis");
        check(MvpSangchiMovement.alignedDirection(open, 360, 210, 480, 226) == null,
                "A player outside the alignment band cannot trigger a charge");
        MvpRoomTemplate.Block pillar = MvpRoomTemplate.TWO_PILLARS.blocks().getFirst();
        double nearPillar = pillar.bottom() + MvpGameRules.HIT_RADIUS / 2;
        check(MvpSangchiMovement.alignedDirection(MvpRoomTemplate.TWO_PILLARS,
                pillar.x() - 32, nearPillar, pillar.right() + 32, nearPillar) == null,
                "The charge requires space for the body to pass the obstacle");

        var charge = movement.nextStep(100, open, 360, 210, right);
        check(charge.dx() == 8.5 && charge.dy() == 0, "The charge is faster than wandering and begins immediately");
        for (long tick = 101; tick < 116; tick++) {
            check(movement.nextStep(tick, open, 360, 210, up).equals(charge), "A charge keeps its initial heading");
        }
        var resumed = movement.nextStep(116, open, 360, 210, right);
        check(Math.abs(resumed.dx()) + Math.abs(resumed.dy()) == 3.6 && !movement.canCharge(129) && movement.canCharge(130),
                "Sangchi resumes wandering before another charge is possible");
        check(movement.nextStep(130, open, 360, 210, up).dy() == -8.5, "Sangchi can charge again after recovery");
        var blocked = movement.nextStep(131, open, 360, MvpGameRules.HIT_RADIUS, null);
        check(Math.abs(blocked.dx()) + Math.abs(blocked.dy()) == 3.6 && blocked.dy() >= 0,
                "The charge ends at a wall and wandering finds a valid step");
        pass("Sangchi wanders cardinally, charges only along a clear line and locks its direction");
    }

    private static void sangchiRoom() {
        long seed = LongStream.range(1, 4096).map(n -> n * 0x9E3779B97F4A7C15L).filter(n -> {
            DungeonLayout layout = MvpDungeonMap.generate(1, n);
            DungeonLayout.Cell first = layout.cell("FIGHT_1");
            return first.templateId().equals("OPEN") && layout.cells().stream().anyMatch(cell -> cell.id().equals("FIGHT_3")
                    && cell.templateId().equals("OPEN") && layout.cells().get(cell.parent()).equals(first) && cell.y() == first.y());
        }).findFirst().orElseThrow();
        var module = MvpGameModule.randomRooms();
        var driver = startedRandom(module, seed);
        travel(module, driver, view(module, driver).doors().getFirst().direction());
        fight(driver);
        MvpDungeonMap.Direction exit = view(module, driver).doors().stream()
                .filter(door -> door.targetRoomId().equals("FIGHT_3")).findFirst().orElseThrow().direction();
        travel(module, driver, exit);

        GameSnapshot.Monster spawned = game(driver).monsters().getFirst();
        check(spawned.kindId().equals(MvpSangchiMovement.KIND_ID), "The generated third fight spawns Sangchi");
        move(driver, "P1", 0, 1);
        GameSnapshot.Monster charging = game(driver).monsters().getFirst();
        int heading = Integer.signum(player(game(driver), "P1").x() + MvpGameRules.PLAYER_SIZE / 2 - spawned.x());
        check((charging.x() - spawned.x()) * heading >= 8 && charging.y() == spawned.y(),
                "Entering the rat's row with actual player movement triggers a charge toward the player");
        move(driver, "P1", 0, -1);
        GameSnapshot.Monster afterDodge = game(driver).monsters().getFirst();
        check((afterDodge.x() - charging.x()) * heading >= 8 && afterDodge.y() == charging.y(),
                "Leaving the row does not steer an active charge");
        fight(driver);
        pass("the real Sangchi room reacts to alignment, allows a dodge and can be cleared");
    }

    static List<GameDomainEvent> fight(GameModuleDriver<MvpGameModule.State> driver) {
        return fight(driver, () -> { });
    }

    static List<GameDomainEvent> fight(GameModuleDriver<MvpGameModule.State> driver, Runnable partnerInput) {
        List<GameDomainEvent> events = new ArrayList<>();
        var template = MvpTestNavigation.template(game(driver));
        int budget = template.label() == null ? 300 : 2500;
        for (int i = 0; i < budget && !game(driver).monsters().isEmpty() && game(driver).phase() == GameSnapshot.Phase.RUNNING; i++) {
            GameSnapshot.Player p = player(game(driver), "P1");
            if (template.label() != null) {
                for (var input : MvpTestNavigation.combat(template,p,game(driver).monsters())) { driver.submit("P1",input); }
                partnerInput.run(); events.addAll(driver.step()); continue;
            }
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
            partnerInput.run();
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
        var template = MvpTestNavigation.template(game(driver));
        for (int i = 0; i < (template.label() == null ? 100 : 600) && view(module, driver).roomVisit() == before; i++) {
            GameSnapshot state = game(driver);
            GameSnapshot.Player p = player(state, "P1");
            var size = MvpRoomGrid.sizeOf(state);
            if (template.label() != null) {
                driver.submit("P1",MvpTestNavigation.moveTo(template,p,
                        direction.dx==0?size.centerX():direction.dx<0?-30:size.width()+30,
                        direction.dy==0?size.centerY():direction.dy<0?-30:size.height()+30));
                events.addAll(driver.step()); continue;
            }
            int offset = (direction.dx != 0 ? size.centerY() - p.y() : size.centerX() - p.x()) - MvpGameRules.PLAYER_SIZE / 2;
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
