import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.function.Function;

/** 기존 클로드 시트의 원본 프레임·기준점을 서버 공격 타임라인에 연결한다. */
final class MvpClaudeBossArt {
    private static final String ROOT = "sprites/pixel-grid-v2/bosses/claude-v1/";
    private final BufferedImage[][] hover = new BufferedImage[2][];
    private final BufferedImage[][] glide = new BufferedImage[2][];
    private final BufferedImage[][] paper = new BufferedImage[2][];
    private final BufferedImage[][] beam = new BufferedImage[2][];
    private final BufferedImage[][] beamEffects = new BufferedImage[2][];
    private final BufferedImage[][] slam = new BufferedImage[2][];
    private final BufferedImage[][] hit = new BufferedImage[2][];
    private final BufferedImage[] transition;
    private final BufferedImage[] orbitBack;
    private final BufferedImage[] orbitFront;
    private final BufferedImage[] transitionBack;
    private final BufferedImage[] transitionFront;
    private final BufferedImage[] death;
    private final BufferedImage[] charge;
    private final BufferedImage[] ground;
    private final BufferedImage[] pulses;
    private final BufferedImage projectile;

    static MvpClaudeBossArt load(Function<String, BufferedImage> loader) {
        try { return new MvpClaudeBossArt(loader); }
        catch (IllegalArgumentException missing) { return null; }
    }

    private MvpClaudeBossArt(Function<String, BufferedImage> loader) {
        hover[0] = grid(loader, "hover/hover-front-sheet.png", 128, 144, 4, 16);
        glide[0] = grid(loader, "glide/glide-front-sheet.png", 128, 144, 8, 32);
        paper[0] = grid(loader, "attack/attack-front-sheet.png", 128, 144, 3, 9);
        beam[0] = grid(loader, "beam/beam-4dir-sheet.png", 128, 144, 4, 48);
        beamEffects[0] = grid(loader, "beam/beam-4dir-effects-sheet.png", 224, 224, 4, 48);
        slam[0] = grid(loader, "slam/slam-front-sheet.png", 128, 144, 4, 12);
        hit[0] = grid(loader, "hit/hit-front-sheet.png", 128, 144, 3, 3);
        hover[1] = grid(loader, "phase2/hover-sheet.png", 128, 144, 4, 16);
        glide[1] = grid(loader, "phase2/glide-sheet.png", 128, 144, 8, 32);
        paper[1] = grid(loader, "phase2/paper-attack-sheet.png", 128, 144, 3, 9);
        beam[1] = grid(loader, "phase2/beam-4dir-sheet.png", 128, 144, 4, 48);
        beamEffects[1] = grid(loader, "phase2/beam-effects-sheet.png", 224, 224, 4, 48);
        slam[1] = grid(loader, "phase2/slam-sheet.png", 128, 144, 4, 12);
        hit[1] = grid(loader, "phase2/hit-sheet.png", 128, 144, 3, 3);
        transition = grid(loader, "phase2/transition-sheet.png", 128, 144, 4, 12);
        orbitBack = grid(loader, "phase2/orbit-back-sheet.png", 160, 176, 4, 16);
        orbitFront = grid(loader, "phase2/orbit-front-sheet.png", 160, 176, 4, 16);
        transitionBack = grid(loader, "phase2/transition-orbit-back-sheet.png", 160, 176, 4, 12);
        transitionFront = grid(loader, "phase2/transition-orbit-front-sheet.png", 160, 176, 4, 12);
        death = grid(loader, "death/death-front-sheet.png", 128, 144, 6, 6);
        charge = grid(loader, "attack/charge-front-sheet.png", 72, 44, 3, 9);
        ground = grid(loader, "slam/slam-ground-sheet.png", 104, 80, 4, 24);
        pulses = grid(loader, "slam/patterns/slam-pulse-sheet.png", 56, 64, 7, 14);
        projectile = loader.apply(ROOT + "attack/torn-note.png");
        if (projectile == null) { throw new IllegalArgumentException("Missing torn note sprite"); }
    }

    private static BufferedImage[] grid(Function<String, BufferedImage> loader, String file, int width, int height, int columns, int count) {
        BufferedImage sheet = loader.apply(ROOT + file);
        if (sheet == null || sheet.getWidth() != width * columns || sheet.getHeight() != height * ((count + columns - 1) / columns)) {
            throw new IllegalArgumentException("Invalid Claude sprite sheet: " + file);
        }
        BufferedImage[] frames = new BufferedImage[count];
        for (int frame = 0; frame < count; frame++) { frames[frame] = sheet.getSubimage(frame % columns * width, frame / columns * height, width, height); }
        return frames;
    }

    BufferedImage projectile() { return projectile; }

    java.awt.image.BufferedImage portrait() { return hover[0][0]; }

    MvpSprites.BossFrame body(GameSnapshot.Monster monster, boolean moving, GameSnapshot.Facing movement, long tick, long hitAgeNanos) {
        var time = MvpClaudeBossAttack.timeline(monster.attack());
        if (time == null) { return new MvpSprites.BossFrame(hover[0][0], 132); }
        int phase = time.phaseTwo() ? 1 : 0;
        if (time.pattern() != MvpClaudeBossAttack.Pattern.IDLE) {
            int frame = MvpClaudeBossAttack.bodyFrame(time);
            BufferedImage image = switch (time.pattern()) {
                case PAPER -> paper[phase][frame];
                case BEAM -> beam[phase][time.facing().ordinal() * 12 + frame];
                case SLAM_PLUS, SLAM_X -> slam[phase][frame];
                case TRANSFORM -> transition[frame];
                case IDLE -> throw new IllegalStateException("Idle handled separately");
            };
            return new MvpSprites.BossFrame(image, 132);
        }
        long ageMs = hitAgeNanos / 1_000_000L;
        if (hitAgeNanos >= 0 && ageMs < 180) {
            return new MvpSprites.BossFrame(hit[phase][ageMs < 50 ? 0 : ageMs < 110 ? 1 : 2], 132);
        }
        if (moving && (movement == GameSnapshot.Facing.LEFT || movement == GameSnapshot.Facing.RIGHT)) {
            int frame = (movement == GameSnapshot.Facing.RIGHT ? 16 : 0) + (int) (tick * 50 / 90 % 16);
            return new MvpSprites.BossFrame(glide[phase][frame], 132);
        }
        return new MvpSprites.BossFrame(hover[phase][(int) (tick * 50 / (phase == 0 ? 110 : 100) % 16)], 132);
    }

    MvpSprites.BossFrame death(long ageNanos) {
        int[] ends = {90, 200, 330, 480, 650, 880};
        int frame = 0;
        while (frame < ends.length - 1 && ageNanos / 1_000_000L >= ends[frame]) { frame++; }
        return new MvpSprites.BossFrame(death[frame], 132);
    }

    void paintOrbit(Graphics2D g, GameSnapshot.Monster monster, long tick, boolean front) {
        var time = MvpClaudeBossAttack.timeline(monster.attack());
        if (time == null || !time.phaseTwo()) { return; }
        boolean transforming = time.pattern() == MvpClaudeBossAttack.Pattern.TRANSFORM;
        int frame = transforming ? MvpClaudeBossAttack.bodyFrame(time) : (int) (tick / 2 % 16);
        BufferedImage image = transforming ? (front ? transitionFront : transitionBack)[frame] : (front ? orbitFront : orbitBack)[frame];
        draw(g, image, monster.x(), monster.y() + MvpClaudeBossAttack.FEET_OFFSET, 80, 148);
    }

    void paintGround(Graphics2D graphics, GameSnapshot.Monster monster, MvpRoomGrid.Size room) {
        paintSlam(graphics, monster, room, false);
    }

    private void paintSlam(Graphics2D graphics, GameSnapshot.Monster monster, MvpRoomGrid.Size room, boolean debris) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.clipRect(0, 0, room.width(), room.height());
            for (var pulse : MvpClaudeBossAttack.pulses(monster.attack(), monster.x(), monster.y())) {
                BufferedImage image = pulse.center() ? ground[pulse.frame() + (debris ? 12 : 0)] : pulses[pulse.frame() + (debris ? 7 : 0)];
                draw(g, image, pulse.x(), pulse.y(), pulse.center() ? 52 : 28, pulse.center() ? 48 : 34);
            }
        } finally { g.dispose(); }
    }

    void paintEffects(Graphics2D graphics, GameSnapshot.Monster monster, MvpRoomGrid.Size room) {
        var time = MvpClaudeBossAttack.timeline(monster.attack());
        if (time == null) { return; }
        if (time.pattern() == MvpClaudeBossAttack.Pattern.PAPER) {
            int frame = MvpClaudeBossAttack.bodyFrame(time);
            draw(graphics, charge[frame], monster.x(), monster.y() + (time.phaseTwo() ? 0 : -3), 36, 22);
        }
        paintSlam(graphics, monster, room, true);
        var ray = MvpClaudeBossAttack.beam(monster.attack(), monster.x(), monster.y());
        if (ray == null) { return; }
        int[][] anchors = {{36,15},{208,36},{15,35},{35,208}};
        int direction = ray.facing().ordinal();
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.clipRect(0, 0, room.width(), room.height());
            draw(g, beamEffects[time.phaseTwo() ? 1 : 0][direction * 12 + ray.frame()], ray.x(), ray.y(), anchors[direction][0], anchors[direction][1]);
        } finally { g.dispose(); }
    }

    private static void draw(Graphics2D g, BufferedImage image, double x, double y, int anchorX, int anchorY) {
        double scale = MvpClaudeBossAttack.SPRITE_SCALE;
        g.drawImage(image, (int) Math.round(x - anchorX * scale), (int) Math.round(y - anchorY * scale),
                (int) Math.round(image.getWidth() * scale), (int) Math.round(image.getHeight() * scale), null);
    }
}
