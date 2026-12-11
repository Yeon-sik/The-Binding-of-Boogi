import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import javax.imageio.ImageIO;

/** main의 섬광 경로를 교체해도 피격·종료·벽·중복 처리 계약을 지키는지 검사한다. */
public final class MvpCombatEffectsScreenTest {
    private static final long MS = 1_000_000L;
    private MvpCombatEffectsScreenTest() { }

    public static void main(String[] args) throws Exception {
        var sprites = new MvpSprites();
        check(sprites.paperArt().frame(MvpPaperEffects.Kind.HIT, 0) != null
                && sprites.paperArt().frame(MvpPaperEffects.Kind.RELEASE, 0) != null
                && sprites.paperArt().frame(MvpPaperEffects.Kind.ENEMY_DEATH, 450 * MS) != null,
                "The replacement loads its impact, release and held blood-stain frames");
        var effects = new MvpPaperEffects();
        Path output = Files.createTempDirectory(Files.createDirectories(Path.of("build/mvp-combat-effects")), "screens-");
        var full = world(1, 6, 40, List.of());
        accept(effects, null, full, MvpRoomTemplate.OPEN, 0);
        check(ink(paint(effects, sprites, full, 0), 0, 0, 720, 420) == 0, "An initial snapshot does not replay old combat");

        var hurt = world(2, 5, 20, List.of());
        accept(effects, full, hurt, MvpRoomTemplate.OPEN, MS);
        var hit = paint(effects, sprites, hurt, MS);
        check(ink(hit, 90, 160, 140, 200) > 0 && ink(hit, 330, 190, 390, 240) > 0,
                "Player and monster damage both show the native impact flash");
        capture(output.resolve("hit.png"), effects, sprites, hurt, MS);
        accept(effects, hurt, hurt, MvpRoomTemplate.OPEN, 100 * MS);
        check(ink(paint(effects, sprites, hurt, 201 * MS), 0, 0, 720, 420) == 0,
                "Repeated snapshots do not restart an expired flash");

        var dead = world(3, 5, 0, List.of());
        accept(effects, hurt, dead, MvpRoomTemplate.OPEN, 200 * MS);
        check(ink(paint(effects, sprites, dead, 250 * MS), 310, 125, 410, 240) > 100,
                "A defeated normal monster bursts at its last location");
        capture(output.resolve("defeat.png"), effects, sprites, dead, 250 * MS);
        check(ink(paint(effects, sprites, dead, 650 * MS), 300, 100, 430, 250) > 0,
                "The blood stain remains briefly after the airborne burst");
        check(ink(paint(effects, sprites, dead, 1840 * MS), 0, 0, 720, 420) == 0,
                "Defeat effects end after the burst and held blood-stain timeline");

        effects.reset();
        accept(effects, full, hurt, MvpRoomTemplate.OPEN, 0);
        var terminal = new GameSnapshot(hurt.tick(), GameSnapshot.Phase.TRANSITION, 1, hurt.players(), List.of(), List.of());
        accept(effects, hurt, terminal, MvpRoomTemplate.OPEN, 100 * MS);
        check(ink(paint(effects, sprites, terminal, 150 * MS), 310, 125, 410, 240) > 100,
                "A later terminal state in the same tick still plays the monster's defeat effect");

        effects.reset();
        var firing = world(2, 6, 40, List.of(new GameSnapshot.Bullet("B1", "P1", 136, 194),
                new GameSnapshot.Bullet("B2", "M1", 320, 190, GameSnapshot.Facing.LEFT)));
        accept(effects, full, firing, MvpRoomTemplate.OPEN, 0);
        var shots = paint(effects, sprites, firing, 0);
        check(ink(shots, 90, 175, 170, 215) > 0 && ink(shots, 300, 170, 345, 215) > 0,
                "Player and hostile projectiles both receive a small firing flash");
        capture(output.resolve("shots.png"), effects, sprites, firing, 0);
        effects.reset();
        check(ink(paint(effects, sprites, firing, 0), 0, 0, 720, 420) == 0, "Leaving the room clears active effects");

        var approaching = world(1, 6, 40, List.of(new GameSnapshot.Bullet("B1", "P1", 680, 194)));
        var nearWall = world(2, 6, 40, List.of(new GameSnapshot.Bullet("B1", "P1", 702, 194)));
        var collision = world(3, 6, 40, List.of());
        accept(effects, approaching, nearWall, MvpRoomTemplate.OPEN, 0);
        accept(effects, nearWall, collision, MvpRoomTemplate.OPEN, 50 * MS);
        var wall = paint(effects, sprites, collision, 50 * MS);
        check(ink(wall, 705, 175, 720, 215) > 0 && ink(wall, 680, 175, 697, 215) == 0,
                "A disappearing projectile places its flash at the wall and clips it to the arena");
        capture(output.resolve("wall-impact.png"), effects, sprites, collision, 50 * MS);
        var movedRoom = new GameSnapshot(4, GameSnapshot.Phase.RUNNING, 1, collision.players(), List.of(), List.of(),
                new GameSnapshot.Dungeon(new GameSnapshot.RoomVisit("FIGHT_1", 1), Set.of("FIGHT_1"), Set.of()));
        accept(effects, collision, movedRoom, MvpRoomTemplate.OPEN, 60 * MS);
        check(ink(paint(effects, sprites, movedRoom, 60 * MS), 0, 0, 720, 420) == 0,
                "A room change cannot turn removed actors and bullets into combat effects");

        var beforeTransform = boss(1, MvpClaudeBossAttack.Pattern.PAPER,
                List.of(new GameSnapshot.Bullet("B1", "M1", 300, 250, GameSnapshot.Facing.LEFT)));
        var transforming = boss(2, MvpClaudeBossAttack.Pattern.TRANSFORM, List.of());
        accept(effects, beforeTransform, transforming, MvpRoomTemplate.OPEN, 0);
        check(ink(paint(effects, sprites, transforming, 0), 0, 0, 720, 420) == 0,
                "A boss transformation clearing old bullets does not create false collision flashes");
        rendererVisibility(sprites, full, hurt);
        System.out.println("PASS: sprite combat, player/enemy damage, same-tick terminal defeat, blood stain, wall contact, reset and map visibility");
        System.out.println("Combat effect screenshots: " + output);
    }

    private static void accept(MvpPaperEffects effects, GameSnapshot before, GameSnapshot after,
            MvpRoomTemplate template, long now) {
        if (before != null) { effects.accept(before, template, now); }
        effects.accept(after, template, now);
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

    private static BufferedImage paint(MvpPaperEffects effects, MvpSprites sprites, GameSnapshot frame, long now) {
        var image = new BufferedImage(720, 420, BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        try {
            g.clipRect(0, 0, 720, 420);
            sprites.paperArt().paint(g, effects.active(now), now, true, frame.players());
            sprites.paperArt().paint(g, effects.active(now), now, false, frame.players());
        } finally { g.dispose(); }
        return image;
    }

    private static void capture(Path path, MvpPaperEffects effects, MvpSprites sprites, GameSnapshot frame, long now) throws Exception {
        var image = new BufferedImage(720, 420, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            var renderer = new MvpArenaRenderer(sprites);
            renderer.accept(frame, "P1", now);
            renderer.paint(g, frame, "P1", now, null);
            g.clipRect(0, 0, 720, 420);
            sprites.paperArt().paint(g, effects.active(now), now, true, frame.players());
            sprites.paperArt().paint(g, effects.active(now), now, false, frame.players());
        } finally { g.dispose(); }
        ImageIO.write(image, "png", path.toFile());
    }

    private static void rendererVisibility(MvpSprites sprites, GameSnapshot full, GameSnapshot hurt) {
        var renderer = new MvpArenaRenderer(sprites);
        renderer.accept(full, "P1", 0);
        renderer.accept(hurt, "P1", MS);
        check(different(arena(renderer, hurt, 30 * MS, false), arena(renderer, hurt, 30 * MS, true)),
                "The arena can hide effects behind an expanded map while retaining actors");
        check(!different(arena(renderer, hurt, 250 * MS, false), arena(renderer, hurt, 250 * MS, true)),
                "Expired effects leave no extra overlay in the arena");
    }

    private static BufferedImage arena(MvpArenaRenderer renderer, GameSnapshot world, long now, boolean visible) {
        var image = new BufferedImage(720, 420, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try { renderer.paint(g, world, "P1", now, null, 0, 0, visible); } finally { g.dispose(); }
        return image;
    }

    private static boolean different(BufferedImage first, BufferedImage second) {
        for (int y = 0; y < first.getHeight(); y++) { for (int x = 0; x < first.getWidth(); x++) {
            if (first.getRGB(x, y) != second.getRGB(x, y)) { return true; }
        } }
        return false;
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
