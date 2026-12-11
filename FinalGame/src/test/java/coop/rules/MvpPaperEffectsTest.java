import java.util.List;

/** 서버 상태를 읽는 표시 추적기가 이동·피해 판정에 개입하지 않는지 검사한다. */
public final class MvpPaperEffectsTest {
    private static final long TICK = MvpGameRules.TICK_NANOS;
    private MvpPaperEffectsTest() { }

    public static void main(String[] args) {
        releaseAndExpiry();
        impactAndPiercing();
        enemyDefeat();
        wallAndLanding();
        reversalAndReset();
        boundedEffects();
        realGame();
        realRoomDefeats();
        System.out.println("ALL PAPER EFFECT TESTS PASSED: release, hit, wall, landing, enemy defeats, piercing, return, resets and bounded lifetime");
    }

    private static GameSnapshot world(long tick, List<GameSnapshot.Monster> monsters, GameSnapshot.Bullet... bullets) {
        return new GameSnapshot(tick, GameSnapshot.Phase.RUNNING, 1,
                List.of(new GameSnapshot.Player("P1", 100, 68, 6, 6)), monsters, List.of(bullets));
    }

    private static GameSnapshot.Bullet shot(int x) { return new GameSnapshot.Bullet("B1", "P1", x, 82); }
    private static GameSnapshot.Bullet wallShot(int x) { return new GameSnapshot.Bullet("B1", "P1", x, 100); }
    private static GameSnapshot.Monster monster(int hp) { return new GameSnapshot.Monster("M1", "cat", 220, 82, hp, 40); }
    private static long count(MvpPaperEffects effects, MvpPaperEffects.Kind kind, long now) {
        return effects.active(now).stream().filter(mark -> mark.kind() == kind).count();
    }
    private static void accept(MvpPaperEffects effects, GameSnapshot world) { effects.accept(world, MvpRoomTemplate.OPEN, world.tick() * TICK); }

    private static void releaseAndExpiry() {
        var effects = new MvpPaperEffects();
        accept(effects, world(0, List.of()));
        accept(effects, world(1, List.of(), shot(136)));
        check(count(effects, MvpPaperEffects.Kind.RELEASE, TICK) == 1, "A newly confirmed shot releases once");
        accept(effects, world(1, List.of(), shot(136)));
        accept(effects, world(2, List.of(), shot(158)));
        check(count(effects, MvpPaperEffects.Kind.RELEASE, 2 * TICK) == 1, "Repeated or advancing observations do not replay release");
        check(effects.active(TICK + MvpPaperEffects.Kind.RELEASE.duration()).isEmpty(), "Finished bursts expire exactly");
        effects.reset();
        accept(effects, world(100, List.of(), shot(400)));
        check(effects.active(100 * TICK).isEmpty(), "Joining a running game does not replay old shots");
        effects.reset();
        var companionOwner = new GameSnapshot.Player("P1", 100, 68, 6, 6, 0, 0, List.of("nameless-teammate"), 0);
        effects.accept(new GameSnapshot(0, GameSnapshot.Phase.RUNNING, 1, List.of(companionOwner), List.of(), List.of()), MvpRoomTemplate.OPEN, 0);
        effects.accept(new GameSnapshot(1, GameSnapshot.Phase.RUNNING, 1, List.of(companionOwner), List.of(), List.of(shot(106))), MvpRoomTemplate.OPEN, TICK);
        var release = effects.active(TICK).getFirst();
        check(release.kind() == MvpPaperEffects.Kind.RELEASE && release.x() == 110 && release.angle() == 0,
                "The automatic companion releases from its own side, facing the actual trajectory");
        effects.reset();
        accept(effects, world(0, List.of()));
        accept(effects, world(1, List.of(), new GameSnapshot.Bullet("B1", "P1", 136, 74),
                new GameSnapshot.Bullet("B2", "P1", 136, 90)));
        check(count(effects, MvpPaperEffects.Kind.RELEASE, TICK) == 1, "A double shot shares one muzzle puff");
    }

    private static void impactAndPiercing() {
        var effects = new MvpPaperEffects();
        accept(effects, world(0, List.of(monster(40))));
        accept(effects, world(1, List.of(monster(40)), shot(176)));
        accept(effects, world(2, List.of(monster(40)), shot(198)));
        accept(effects, world(3, List.of(monster(20))));
        check(count(effects, MvpPaperEffects.Kind.HIT, 3 * TICK) == 1, "A removed shot and HP loss share one impact");
        check(count(effects, MvpPaperEffects.Kind.LAND, 3 * TICK) == 0, "A confirmed hit does not also land");
        var mark = effects.active(3 * TICK).stream().filter(m -> m.kind() == MvpPaperEffects.Kind.HIT).findFirst().orElseThrow();
        check(mark.x() >= 198 && mark.x() <= 220, "Impact stays on the incoming segment");
        effects.reset();
        accept(effects, world(10, List.of(monster(40)), shot(198)));
        accept(effects, world(11, List.of(monster(20)), shot(220)));
        check(count(effects, MvpPaperEffects.Kind.HIT, 11 * TICK) == 1
                && count(effects, MvpPaperEffects.Kind.LAND, 11 * TICK) == 0, "Piercing can hit without disappearing");
        effects.reset();
        accept(effects, world(20, List.of(monster(40))));
        accept(effects, world(21, List.of(monster(20))));
        check(count(effects, MvpPaperEffects.Kind.HIT, 21 * TICK) == 1, "Immediate or batched hits need not retain a projectile");
    }

    private static void wallAndLanding() {
        var effects = new MvpPaperEffects();
        var template = MvpRoomTemplate.TWO_PILLARS;
        effects.accept(world(0, List.of()), template, 0);
        effects.accept(world(1, List.of(), wallShot(198)), template, TICK);
        effects.accept(world(2, List.of(), wallShot(206)), template, 2 * TICK);
        effects.accept(world(3, List.of()), template, 3 * TICK);
        var wall = effects.active(3 * TICK).stream().filter(m -> m.kind() == MvpPaperEffects.Kind.WALL).findFirst().orElseThrow();
        check(wall.x() == 210 && wall.y() == 100, "Wall impact clips to the actual pillar face");
        check(count(effects, MvpPaperEffects.Kind.LAND, 3 * TICK) == 0, "Walls and free-floor landings differ");
        effects.reset();
        accept(effects, world(10, List.of(), shot(500)));
        accept(effects, world(11, List.of(), shot(522)));
        accept(effects, world(12, List.of()));
        var landed = effects.active(12 * TICK).stream().filter(m -> m.kind() == MvpPaperEffects.Kind.LAND).findFirst().orElseThrow();
        check(landed.x() == 544 && landed.y() == 82 && landed.angle() == 0, "A spent shot falls at its travel end with screen-down gravity");
        effects.reset();
        effects.accept(world(30, List.of(), wallShot(190)), template, 30 * TICK);
        effects.accept(world(31, List.of(), wallShot(198)), template, 31 * TICK);
        effects.accept(world(34, List.of()), template, 34 * TICK);
        wall = effects.active(34 * TICK).stream().filter(m -> m.kind() == MvpPaperEffects.Kind.WALL).findFirst().orElseThrow();
        check(wall.x() == 210, "A batched snapshot cannot move an impact through a wall");
    }

    private static void enemyDefeat() {
        var effects = new MvpPaperEffects();
        var enemies = List.of(new GameSnapshot.Monster("M1", "cat", 220, 100, 20, 40),
                new GameSnapshot.Monster("M2", "chicken", 340, 180, 20, 40),
                new GameSnapshot.Monster("M3", "sangchi", 460, 100, 20, 40));
        accept(effects, world(0, enemies));
        accept(effects, world(1, List.of()));
        check(count(effects, MvpPaperEffects.Kind.ENEMY_DEATH, TICK) == 3, "All three ordinary enemies play a defeat effect");
        var death = effects.active(TICK).stream().filter(mark -> mark.kind() == MvpPaperEffects.Kind.ENEMY_DEATH).findFirst().orElseThrow();
        check(death.x() == 220 && death.y() == 86, "The cloud is anchored to the defeated body");
        accept(effects, world(1, List.of()));
        accept(effects, world(2, List.of()));
        check(count(effects, MvpPaperEffects.Kind.ENEMY_DEATH, 2 * TICK) == 3, "Empty and duplicate snapshots do not replay defeats");
        check(effects.active(TICK + MvpPaperEffects.Kind.ENEMY_DEATH.duration()).isEmpty(), "The death burst and its held blood stain expire");
        var kind = MvpPaperEffects.Kind.ENEMY_DEATH;
        check(!kind.behindActors(0) && kind.behindActors(kind.frameNanos * 6), "Airborne fragments settle onto the floor layer");
        var held = new MvpPaperEffects.Mark(kind, 220, 86, 0, 0);
        check(held.frame(kind.frameNanos * 9) == 7 && held.frame(kind.duration()) == -1,
                "The final blood-stain frame holds without indexing past its sheet");
        effects.reset();
        accept(effects, world(10, List.of(monster(40))));
        accept(effects, world(11, List.of(monster(20))));
        check(count(effects, MvpPaperEffects.Kind.ENEMY_DEATH, 11 * TICK) == 0, "A nonlethal hit never emits a death cloud");
        effects.reset();
        accept(effects, world(20, List.of(monster(20))));
        accept(effects, world(21, List.of(monster(0))));
        accept(effects, world(22, List.of()));
        check(count(effects, MvpPaperEffects.Kind.ENEMY_DEATH, 22 * TICK) == 1, "Zero HP followed by removal is one defeat");
        check(count(effects, MvpPaperEffects.Kind.HIT, 22 * TICK) == 1, "Removal of an already defeated enemy does not replay its impact");
        effects.reset();
        var bosses = List.of(new GameSnapshot.Monster("M1", "vscode", 220, 100, 20, 400),
                new GameSnapshot.Monster("M2", "claude", 340, 180, 20, 600),
                new GameSnapshot.Monster("M3", "chaser", 460, 100, 20, 40));
        accept(effects, world(30, bosses));
        accept(effects, world(31, List.of()));
        check(count(effects, MvpPaperEffects.Kind.ENEMY_DEATH, 31 * TICK) == 0, "Bosses retain their native death animation");
        effects.reset();
        accept(effects, world(40, enemies));
        var next = world(41, List.of());
        effects.accept(new GameSnapshot(41, next.phase(), 2, next.players(), next.monsters(), next.bullets()), MvpRoomTemplate.OPEN, 41 * TICK);
        check(effects.active(41 * TICK).isEmpty(), "A stage change does not look like mass enemy death");
    }

    private static void reversalAndReset() {
        var effects = new MvpPaperEffects();
        accept(effects, world(0, List.of()));
        accept(effects, world(1, List.of(), shot(200)));
        accept(effects, world(2, List.of(), shot(222)));
        accept(effects, world(3, List.of(), shot(200)));
        check(count(effects, MvpPaperEffects.Kind.LAND, 3 * TICK) == 0, "Returning paper stays in flight at its turn");
        var before = world(3, List.of(), shot(200));
        effects.accept(new GameSnapshot(4, GameSnapshot.Phase.RUNNING, 2, before.players(), List.of(), List.of()),
                MvpRoomTemplate.OPEN, 4 * TICK);
        check(effects.active(4 * TICK).isEmpty(), "Changing stages clears both active effects and old flights");
        effects.reset();
        accept(effects, world(10, List.of(), shot(300)));
        accept(effects, world(30, List.of()));
        check(effects.active(30 * TICK).isEmpty(), "A long reconnection gap does not invent a volley of impacts");
        var hostile = new GameSnapshot.Bullet("B2", "M1", 200, 82, GameSnapshot.Facing.RIGHT);
        effects.reset();
        accept(effects, world(40, List.of()));
        accept(effects, world(41, List.of(), hostile));
        accept(effects, world(42, List.of()));
        check(effects.active(42 * TICK).isEmpty(), "Enemy shots do not use player paper effects");
        effects.reset();
        var insured = new GameSnapshot.Player("P1", 100, 68, 6, 6, 0, 0, List.of("undo-key"), 0);
        effects.accept(new GameSnapshot(50, GameSnapshot.Phase.RUNNING, 1, List.of(insured), List.of(monster(40)), List.of(shot(198))), MvpRoomTemplate.OPEN, 50 * TICK);
        effects.accept(world(51, List.of()), MvpRoomTemplate.OPEN, 51 * TICK);
        check(effects.active(51 * TICK).isEmpty(), "A revival reset does not invent kills or falling projectiles");
    }

    private static void boundedEffects() {
        var effects = new MvpPaperEffects();
        accept(effects, world(0, List.of()));
        for (int tick = 1; tick <= 4; tick++) {
            var shots = new GameSnapshot.Bullet[80];
            for (int i = 0; i < shots.length; i++) { shots[i] = new GameSnapshot.Bullet("B" + (tick * 100 + i), "P1", 136, 82); }
            effects.accept(world(tick, List.of(), shots), MvpRoomTemplate.OPEN, tick * TICK);
            check(effects.active(tick * TICK).size() <= MvpPaperEffects.MAX_EFFECTS, "A busy room bounds the particle list");
        }
        check(effects.active(2_000_000_000L).isEmpty(), "All effects are transient");
    }

    private static void realGame() {
        var setup = MvpGameModule.PLAN.setup("R1", "00000000000000000000000000000001", List.of("P1", "P2"), 0);
        var driver = new GameModuleDriver<>(new MvpGameModule(), setup);
        driver.setReady("P1", true);
        driver.setReady("P2", true);
        var effects = new MvpPaperEffects();
        var seen = java.util.EnumSet.noneOf(MvpPaperEffects.Kind.class);
        effects.accept(driver.snapshot().orElseThrow(), MvpRoomTemplate.OPEN, 0);
        for (int tick = 1; tick <= 28; tick++) {
            if (tick % 6 == 1) { driver.submit("P1", new GameInput.Attack(1, 0)); }
            driver.step();
            var next = driver.snapshot().orElseThrow();
            effects.accept(next, MvpRoomTemplate.OPEN, tick * TICK);
            for (var mark : effects.active(tick * TICK)) { seen.add(mark.kind()); }
        }
        check(seen.contains(MvpPaperEffects.Kind.RELEASE) && seen.contains(MvpPaperEffects.Kind.HIT),
                "Real accepted inputs produce release and impact cues through the unchanged module");
    }

    private static void realRoomDefeats() {
        for (var template : List.of(MvpRoomTemplate.CHICKEN_COOPS, MvpRoomTemplate.RAT_MAZE, MvpRoomTemplate.NYANG_CROSSFIRE)) {
            var module = MvpGameModule.roomPractice(template);
            var driver = new GameModuleDriver<>(module, MvpGameModule.RANDOM_PLAN.setup("R1", "1".repeat(32), List.of("P1", "P2"), 0));
            driver.setReady("P1", true); driver.setReady("P2", true);
            MvpDungeonTest.travel(module, driver, MvpDungeonMap.Direction.RIGHT);
            var effects = new MvpPaperEffects();
            var initial = driver.snapshot().orElseThrow();
            effects.accept(initial, template, initial.tick() * TICK);
            int deaths = 0;
            for (int tick = 0; tick < 5000; tick++) {
                var game = driver.snapshot().orElseThrow();
                if (game.monsters().isEmpty() || game.phase() != GameSnapshot.Phase.RUNNING) { break; }
                var player = game.players().stream().filter(p -> p.hp() > 0).findFirst().orElseThrow();
                for (var input : MvpTestNavigation.combat(template, player, game.monsters())) { driver.submit(player.playerId(), input); }
                var events = driver.step();
                var next = driver.snapshot().orElseThrow();
                long now = next.tick() * TICK;
                effects.accept(next, template, now);
                long emitted = effects.active(now).stream().filter(mark -> mark.kind() == MvpPaperEffects.Kind.ENEMY_DEATH && mark.startedAt() == now).count();
                check(emitted == events.stream().filter(event -> event instanceof GameDomainEvent.MonsterKilled).count(),
                        "Every real server kill produces one client defeat cue, including the last room enemy: " + template);
                deaths += (int) emitted;
            }
            check(driver.snapshot().orElseThrow().monsters().isEmpty() && deaths == initial.monsters().size(),
                    "Actual combat clears every ordinary enemy with exactly one effect: " + template);
        }
    }

    private static void check(boolean condition, String reason) { if (!condition) { throw new AssertionError(reason); } }
}
