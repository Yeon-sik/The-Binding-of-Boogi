import java.util.List;

/** 적 탄은 발사자별 효과를 사용하고, 충돌 순서와 일괄 제거를 구분한다. */
public final class MvpEnemyProjectileEffectsTest {
    private static final long TICK = MvpGameRules.TICK_NANOS;
    private MvpEnemyProjectileEffectsTest() { }

    public static void main(String[] args) {
        threeFamilies();
        contactAndWalls();
        volleyAndCleanup();
        baselineAndReset();
        realAttacks();
        System.out.println("ALL ENEMY PROJECTILE EFFECT TESTS PASSED: three families, volleys, contacts, wall order, cleanup and real attacks");
    }

    private static GameSnapshot.Monster enemy(String kind) { return new GameSnapshot.Monster("M1", kind, 70, 114, 40, 600); }
    private static GameSnapshot.Bullet shot(String id, int x, int y) {
        return new GameSnapshot.Bullet(id, "M1", x, y, GameSnapshot.Facing.RIGHT);
    }
    private static GameSnapshot world(long tick, String kind, GameSnapshot.Bullet... shots) {
        return new GameSnapshot(tick, GameSnapshot.Phase.RUNNING, 1,
                List.of(new GameSnapshot.Player("P1", 100, 100, 6, 6)), List.of(enemy(kind)), List.of(shots));
    }
    private static void accept(MvpPaperEffects fx, GameSnapshot snapshot) {
        fx.accept(snapshot, MvpRoomTemplate.OPEN, snapshot.tick() * TICK);
    }
    private static long count(MvpPaperEffects fx, MvpPaperEffects.Kind kind, long now) {
        return fx.active(now).stream().filter(mark -> mark.kind() == kind).count();
    }

    private static void threeFamilies() {
        String[] families = {MvpNyangAttack.KIND_ID, MvpVscodeBossAttack.KIND_ID, MvpClaudeBossAttack.KIND_ID};
        var release = new MvpPaperEffects.Kind[] {MvpPaperEffects.Kind.NYANG_RELEASE, MvpPaperEffects.Kind.ERROR_RELEASE, MvpPaperEffects.Kind.NOTE_RELEASE};
        var impact = new MvpPaperEffects.Kind[] {MvpPaperEffects.Kind.NYANG_IMPACT, MvpPaperEffects.Kind.ERROR_IMPACT, MvpPaperEffects.Kind.NOTE_IMPACT};
        for (int i = 0; i < families.length; i++) {
            var fx = new MvpPaperEffects();
            accept(fx, world(0, families[i]));
            accept(fx, world(1, families[i], shot("B1", 70, 114)));
            check(count(fx, release[i], TICK) == 1, "New confirmed shot uses its owner's release: " + families[i]);
            accept(fx, world(2, families[i], shot("B1", 80, 114)));
            accept(fx, world(3, families[i], shot("B1", 90, 114)));
            var removed = world(4, families[i]);
            accept(fx, removed); accept(fx, removed);
            check(count(fx, impact[i], 4 * TICK) == 1, "A removed hostile shot impacts once even without HP loss: " + families[i]);
            check(fx.active(4 * TICK).stream().allMatch(mark -> mark.kind().enemyProjectile()), "Hostile shots never use friendly-paper cues");
            check(fx.active(1_000_000_000L).isEmpty(), "Enemy projectile effects are transient");
        }
    }

    private static void contactAndWalls() {
        var fx = new MvpPaperEffects();
        accept(fx, world(0, "cat"));
        accept(fx, world(1, "cat", shot("B1", 70, 114)));
        accept(fx, world(2, "cat", shot("B1", 80, 114)));
        accept(fx, world(3, "cat", shot("B1", 90, 114)));
        accept(fx, world(4, "cat"));
        var contact = fx.active(4 * TICK).stream().filter(m -> m.kind() == MvpPaperEffects.Kind.NYANG_IMPACT).findFirst().orElseThrow();
        check(Math.abs(contact.x() - (100 - MvpNyangAttack.SHOT_RADIUS)) < 0.0001 && contact.y() == 114,
                "Contact follows the enlarged main-branch spit collision radius");
        fx.reset();
        var template = MvpRoomTemplate.TWO_PILLARS;
        fx.accept(world(10, "vscode"), template, 10 * TICK);
        fx.accept(world(11, "vscode", shot("B2", 198, 100)), template, 11 * TICK);
        fx.accept(world(12, "vscode", shot("B2", 206, 100)), template, 12 * TICK);
        var hidden = new GameSnapshot.Player("P1", 220, 86, 6, 6);
        var removed = new GameSnapshot(13, GameSnapshot.Phase.RUNNING, 1, List.of(hidden), List.of(enemy("vscode")), List.of());
        fx.accept(removed, template, 13 * TICK);
        var wall = fx.active(13 * TICK).stream().filter(m -> m.kind() == MvpPaperEffects.Kind.ERROR_IMPACT).findFirst().orElseThrow();
        check(wall.x() == 210 && wall.y() == 100, "The pillar stops the impact before the player behind it");
        fx.reset();
        accept(fx, world(20, "claude", shot("B3", 690, 300)));
        accept(fx, world(21, "claude", shot("B3", 702, 306)));
        accept(fx, world(23, "claude"));
        var edge = fx.active(23 * TICK).stream().filter(m -> m.kind() == MvpPaperEffects.Kind.NOTE_IMPACT).findFirst().orElseThrow();
        check(edge.x() == MvpRoomGrid.CLASSIC.width() && Math.abs(edge.angle() - Math.atan2(6, 12)) < 0.0001,
                "Batched disappearance clips to the room edge and uses observed diagonal velocity");
    }

    private static void volleyAndCleanup() {
        var fx = new MvpPaperEffects();
        accept(fx, world(0, "vscode"));
        accept(fx, world(1, "vscode", shot("B1", 70, 114), shot("B2", 70, 114), shot("B3", 70, 114)));
        check(count(fx, MvpPaperEffects.Kind.ERROR_RELEASE, TICK) == 1, "A triple volley shares one release flash");
        accept(fx, world(2, "vscode", shot("B1", 82, 112), shot("B2", 82, 114), shot("B3", 82, 116)));
        accept(fx, world(3, "vscode"));
        check(count(fx, MvpPaperEffects.Kind.ERROR_IMPACT, 3 * TICK) == 3, "The three physical impacts remain independent");
        fx.reset();
        accept(fx, world(10, "claude"));
        accept(fx, world(11, "claude", shot("B1", 46, 120), shot("B2", 70, 111), shot("B3", 94, 120)));
        check(count(fx, MvpPaperEffects.Kind.NOTE_RELEASE, 11 * TICK) == 3, "Separate first-phase hands keep separate release positions");
        var attack = new MvpClaudeBossAttack(0, 1);
        attack.startSecondPhase(12, 300);
        var transformed = new GameSnapshot.Monster("M1", "claude", 70, 114, 300, 600, attack.pose(12));
        accept(fx, new GameSnapshot(12, GameSnapshot.Phase.RUNNING, 1, world(12, "claude").players(), List.of(transformed), List.of()));
        check(count(fx, MvpPaperEffects.Kind.NOTE_IMPACT, 12 * TICK) == 0, "Transformation cleanup is not a spray of fake impacts");
        fx.reset();
        accept(fx, world(20, "cat", shot("B1", 70, 114)));
        accept(fx, new GameSnapshot(21, GameSnapshot.Phase.RUNNING, 1, world(21, "cat").players(), List.of(), List.of()));
        check(count(fx, MvpPaperEffects.Kind.NYANG_IMPACT, 21 * TICK) == 0, "Clearing a room discards hostile shots quietly");
        fx.reset();
        accept(fx, world(30, "cat", shot("B1", 70, 114)));
        var survivor = new GameSnapshot.Monster("M2", "chicken", 400, 300, 40, 40);
        accept(fx, new GameSnapshot(31, GameSnapshot.Phase.RUNNING, 1, world(31, "cat").players(), List.of(survivor), List.of(shot("B1", 80, 114))));
        accept(fx, new GameSnapshot(32, GameSnapshot.Phase.RUNNING, 1, world(32, "cat").players(), List.of(survivor), List.of()));
        check(count(fx, MvpPaperEffects.Kind.NYANG_IMPACT, 32 * TICK) == 1, "A shot keeps its family after its shooter dies");
    }

    private static void baselineAndReset() {
        var fx = new MvpPaperEffects();
        accept(fx, world(0, "cat", shot("B1", 70, 114)));
        check(fx.active(0).isEmpty(), "Joining a running game never replays an old launch");
        accept(fx, world(1, "cat", shot("B1", 80, 114)));
        accept(fx, world(20, "cat"));
        check(fx.active(20 * TICK).isEmpty(), "Reconnect gaps clear hostile trajectories without invented impacts");
        accept(fx, world(21, "cat", shot("B2", 70, 114)));
        check(!fx.active(21 * TICK).isEmpty(), "The new baseline resumes normal release effects");
        var old = world(22, "cat");
        accept(fx, new GameSnapshot(22, GameSnapshot.Phase.RUNNING, 2, old.players(), old.monsters(), old.bullets()));
        check(fx.active(22 * TICK).isEmpty(), "Stage changes clear hostile effects and tracked shots");
    }

    private static void realAttacks() {
        var module = MvpGameModule.roomPractice(MvpRoomTemplate.OPEN);
        var cat = new GameModuleDriver<>(module, MvpGameModule.RANDOM_PLAN.setup("R1", "1".repeat(32), List.of("P1", "P2"), 0));
        cat.setReady("P1", true); cat.setReady("P2", true);
        MvpDungeonTest.travel(module, cat, MvpDungeonMap.Direction.RIGHT);
        observeReal(cat, MvpPaperEffects.Kind.NYANG_RELEASE, MvpPaperEffects.Kind.NYANG_IMPACT, true);
        observeReal(MvpVscodeBossAttackTest.startedBoss(), MvpPaperEffects.Kind.ERROR_RELEASE, MvpPaperEffects.Kind.ERROR_IMPACT, false);
        observeReal(MvpClaudeBossAttackTest.startedBoss(), MvpPaperEffects.Kind.NOTE_RELEASE, MvpPaperEffects.Kind.NOTE_IMPACT, true);
    }

    private static void observeReal(GameModuleDriver<MvpGameModule.State> driver,
            MvpPaperEffects.Kind release, MvpPaperEffects.Kind impact, boolean approach) {
        var fx = new MvpPaperEffects();
        accept(fx, driver.snapshot().orElseThrow());
        boolean fired = false, collided = false;
        for (int tick = 0; tick < 240 && !(fired && collided); tick++) {
            var before = driver.snapshot().orElseThrow();
            if (before.phase() != GameSnapshot.Phase.RUNNING) { break; }
            if (approach && tick < 24) { driver.submit("P1", new GameInput.Move(release == MvpPaperEffects.Kind.NYANG_RELEASE ? 1 : 0,
                    release == MvpPaperEffects.Kind.NOTE_RELEASE ? -1 : 0)); }
            else { driver.submit("P1", new GameInput.Move(0, 0)); }
            driver.step();
            var next = driver.snapshot().orElseThrow(); accept(fx, next);
            long now = next.tick() * TICK;
            fired |= count(fx, release, now) > 0;
            collided |= count(fx, impact, now) > 0;
        }
        check(fired && collided, "Actual server combat produces release and impact effects: " + release);
    }

    private static void check(boolean condition, String reason) { if (!condition) { throw new AssertionError(reason); } }
}
