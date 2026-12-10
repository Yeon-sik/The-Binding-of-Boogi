import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import javax.imageio.ImageIO;

/** 실제 배포 에셋으로 발사·피격·처치·벽 접촉과 효과 수명을 검사한다. */
public final class MvpCombatEffectsScreenTest {
    private static final long MS = 1_000_000L;
    private MvpCombatEffectsScreenTest() { }

    public static void main(String[] args) throws Exception {
        var sprites = new MvpSprites();
        check(sprites.combatImpact() != null && sprites.combatMuzzle() != null && sprites.defeatSparks(450 * MS) != null,
                "Combat effects load the existing impact, muzzle and sparks assets");
        var effects = new MvpCombatEffects();
        Path output = Files.createTempDirectory(Files.createDirectories(Path.of("build/mvp-combat-effects")), "screens-");
        var full = world(1, 6, 40, List.of());
        effects.accept(null, full, MvpRoomTemplate.OPEN, 0);
        check(ink(paint(effects, sprites, full, 0), 0, 0, 720, 420) == 0, "An initial snapshot does not replay old combat");

        var hurt = world(2, 5, 20, List.of());
        effects.accept(full, hurt, MvpRoomTemplate.OPEN, MS);
        var hit = paint(effects, sprites, hurt, MS);
        check(ink(hit, 90, 160, 140, 200) > 0 && ink(hit, 330, 190, 390, 240) > 0,
                "Player and monster damage both show the native impact flash");
        capture(output.resolve("hit.png"), effects, sprites, hurt, MS);
        effects.accept(hurt, hurt, MvpRoomTemplate.OPEN, 100 * MS);
        check(ink(paint(effects, sprites, hurt, 181 * MS), 0, 0, 720, 420) == 0,
                "Repeated snapshots do not restart an expired flash");

        var dead = world(3, 5, 0, List.of());
        effects.accept(hurt, dead, MvpRoomTemplate.OPEN, 200 * MS);
        check(ink(paint(effects, sprites, dead, 250 * MS), 310, 125, 410, 240) > 100,
                "A defeated normal monster fades from its last location");
        capture(output.resolve("defeat.png"), effects, sprites, dead, 250 * MS);
        check(ink(paint(effects, sprites, dead, 650 * MS), 300, 100, 430, 250) > 0,
                "The existing sparks continue after the body fades");
        check(ink(paint(effects, sprites, dead, 970 * MS), 0, 0, 720, 420) == 0,
                "Defeat effects end after the native 770ms timeline");

        effects.reset();
        effects.accept(full, hurt, MvpRoomTemplate.OPEN, 0);
        var terminal = new GameSnapshot(hurt.tick(), GameSnapshot.Phase.TRANSITION, 1, hurt.players(), List.of(), List.of());
        effects.accept(hurt, terminal, MvpRoomTemplate.OPEN, 100 * MS);
        check(ink(paint(effects, sprites, terminal, 150 * MS), 310, 125, 410, 240) > 100,
                "A later terminal state in the same tick still plays the monster's defeat effect");

        effects.reset();
        var firing = world(2, 6, 40, List.of(new GameSnapshot.Bullet("B1", "P1", 136, 194),
                new GameSnapshot.Bullet("B2", "M1", 320, 190, GameSnapshot.Facing.LEFT)));
        effects.accept(full, firing, MvpRoomTemplate.OPEN, 0);
        var shots = paint(effects, sprites, firing, 0);
        check(ink(shots, 90, 175, 140, 215) > 0 && ink(shots, 300, 170, 345, 215) > 0,
                "Player and hostile projectiles both receive a small firing flash");
        capture(output.resolve("shots.png"), effects, sprites, firing, 0);
        effects.reset();
        check(ink(paint(effects, sprites, firing, 0), 0, 0, 720, 420) == 0, "Leaving the room clears active effects");

        var approaching = world(1, 6, 40, List.of(new GameSnapshot.Bullet("B1", "P1", 680, 194)));
        var nearWall = world(2, 6, 40, List.of(new GameSnapshot.Bullet("B1", "P1", 702, 194)));
        var collision = world(3, 6, 40, List.of());
        effects.accept(approaching, nearWall, MvpRoomTemplate.OPEN, 0);
        effects.accept(nearWall, collision, MvpRoomTemplate.OPEN, 50 * MS);
        var wall = paint(effects, sprites, collision, 50 * MS);
        check(ink(wall, 705, 175, 720, 215) > 0 && ink(wall, 680, 175, 697, 215) == 0,
                "A disappearing projectile places its flash at the wall and clips it to the arena");
        capture(output.resolve("wall-impact.png"), effects, sprites, collision, 50 * MS);
        var movedRoom = new GameSnapshot(4, GameSnapshot.Phase.RUNNING, 1, collision.players(), List.of(), List.of(),
                new GameSnapshot.Dungeon(new GameSnapshot.RoomVisit("FIGHT_1", 1), Set.of("FIGHT_1"), Set.of()));
        effects.accept(collision, movedRoom, MvpRoomTemplate.OPEN, 60 * MS);
        check(ink(paint(effects, sprites, movedRoom, 60 * MS), 0, 0, 720, 420) == 0,
                "A room change cannot turn removed actors and bullets into combat effects");

        var beforeTransform = boss(1, MvpClaudeBossAttack.Pattern.PAPER,
                List.of(new GameSnapshot.Bullet("B1", "M1", 300, 250, GameSnapshot.Facing.LEFT)));
        var transforming = boss(2, MvpClaudeBossAttack.Pattern.TRANSFORM, List.of());
        effects.accept(beforeTransform, transforming, MvpRoomTemplate.OPEN, 0);
        check(ink(paint(effects, sprites, transforming, 0), 0, 0, 720, 420) == 0,
                "A boss transformation clearing old bullets does not create false collision flashes");
        System.out.println("PASS: native combat assets, player/enemy firing and damage, defeat fade, sparks, wall contact, deduplication and room reset");
        System.out.println("Combat effect screenshots: " + output);
    }

    private static GameSnapshot world(long tick, int hp, int monsterHp, List<GameSnapshot.Bullet> bullets) {
        return new GameSnapshot(tick, GameSnapshot.Phase.RUNNING, 1,
                List.of(new GameSnapshot.Player("P1", 100, 180, hp, 6)),
                monsterHp == 0 ? List.of() : List.of(new GameSnapshot.Monster("M1", "cat", 360, 210, monsterHp, 40)), bullets);
    }

    private static GameSnapshot boss(long tick, MvpClaudeBossAttack.Pattern pattern, List<GameSnapshot.Bullet> bullets) {
        return new GameSnapshot(tick, GameSnapshot.Phase.RUNNING, 1, world(tick, 6, 0, List.of()).players(),
                List.of(new GameSnapshot.Monster("M1", "claude", 400, 210, 300, 600,
                        new GameSnapshot.MonsterAttack(GameSnapshot.Facing.DOWN, 512 + pattern.ordinal() * 64))), bullets);
    }

    private static BufferedImage paint(MvpCombatEffects effects, MvpSprites sprites, GameSnapshot frame, long now) {
        var image = new BufferedImage(720, 420, BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        try { effects.paint(g, sprites, frame, now); } finally { g.dispose(); }
        return image;
    }

    private static void capture(Path path, MvpCombatEffects effects, MvpSprites sprites, GameSnapshot frame, long now) throws Exception {
        var image = new BufferedImage(720, 420, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            var renderer = new MvpArenaRenderer(sprites);
            renderer.accept(frame, "P1", now);
            renderer.paint(g, frame, "P1", now, null);
            effects.paint(g, sprites, frame, now);
        } finally { g.dispose(); }
        ImageIO.write(image, "png", path.toFile());
    }

    private static int ink(BufferedImage image, int left, int top, int right, int bottom) {
        int count = 0;
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) { if (image.getRGB(x, y) >>> 24 != 0) { count++; } }
        }
        return count;
    }

    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
