import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Function;

/** 공격 몸체, 바닥 예고·파동, 타격 효과를 서버 공격 프레임에 맞춰 표시한다. */
final class MvpVscodeBossArt {
    private static final String ROOT = "sprites/pixel-grid-v2/bosses/vscode-v1/";
    private final Map<MvpVscodeBossAttack.Pattern, BufferedImage[]> bodies;
    private final Map<MvpVscodeBossAttack.Effect, BufferedImage[]> ground;
    private final BufferedImage[] leftSlam;
    private final BufferedImage errorShot;
    private final BufferedImage slamImpact;
    private final BufferedImage sweepImpact;

    // VS Code 보스의 몸체와 공격 효과 이미지를 보관한다.
    private MvpVscodeBossArt(Map<MvpVscodeBossAttack.Pattern, BufferedImage[]> bodies,
            Map<MvpVscodeBossAttack.Effect, BufferedImage[]> ground, BufferedImage[] leftSlam,
            BufferedImage errorShot, BufferedImage slamImpact, BufferedImage sweepImpact) {
        this.bodies = bodies; this.ground = ground; this.leftSlam = leftSlam;
        this.errorShot = errorShot; this.slamImpact = slamImpact; this.sweepImpact = sweepImpact;
    }

    // VS Code 보스의 공격 패턴별 이미지와 발사체를 불러온다.
    static MvpVscodeBossArt load(Function<String, BufferedImage> loader) {
        var bodies = new EnumMap<MvpVscodeBossAttack.Pattern, BufferedImage[]>(MvpVscodeBossAttack.Pattern.class);
        bodies.put(MvpVscodeBossAttack.Pattern.ERROR_SHOT, strip(loader, "attack/attack-front-sheet.png", 144, 144, 7));
        bodies.put(MvpVscodeBossAttack.Pattern.CABLE_SLAM, strip(loader, "slam/slam-front-sheet.png", 144, 144, 7));
        bodies.put(MvpVscodeBossAttack.Pattern.CABLE_SWEEP, strip(loader, "sweep/sweep-front-sheet.png", 144, 144, 7));
        var ground = new EnumMap<MvpVscodeBossAttack.Effect, BufferedImage[]>(MvpVscodeBossAttack.Effect.class);
        ground.put(MvpVscodeBossAttack.Effect.SLAM_WARNING, strip(loader, "slam/slam-warning-sheet.png", 56, 64, 2));
        ground.put(MvpVscodeBossAttack.Effect.SLAM_WAVE, strip(loader, "slam/slam-shockwave-sheet.png", 56, 64, 6));
        ground.put(MvpVscodeBossAttack.Effect.SWEEP_WARNING, strip(loader, "sweep/sweep-warning-sheet.png", 168, 88, 2));
        ground.put(MvpVscodeBossAttack.Effect.SWEEP_WAVE, strip(loader, "sweep/sweep-trail-sheet.png", 168, 88, 3));
        BufferedImage[] left = strip(loader, "slam/slam-left-arm-sheet.png", 144, 144, 7);
        BufferedImage shot = loader.apply(ROOT + "attack/error-shot.png");
        BufferedImage slam = loader.apply(ROOT + "slam/slam-impact.png");
        BufferedImage sweep = loader.apply(ROOT + "sweep/sweep-flash.png");
        if (left == null || shot == null || slam == null || sweep == null
                || bodies.values().stream().anyMatch(value -> value == null)
                || ground.values().stream().anyMatch(value -> value == null)) { return null; }
        return new MvpVscodeBossArt(bodies, ground, left, shot, slam, sweep);
    }

    // 스프라이트 줄을 지정한 크기와 개수의 프레임으로 자른다.
    private static BufferedImage[] strip(Function<String, BufferedImage> loader, String file, int width, int height, int count) {
        BufferedImage sheet = loader.apply(ROOT + file);
        if (sheet == null || sheet.getWidth() != width * count || sheet.getHeight() != height) { return null; }
        var frames = new BufferedImage[count];
        for (int i = 0; i < count; i++) { frames[i] = sheet.getSubimage(i * width, 0, width, height); }
        return frames;
    }

    // VS Code 보스의 오류 발사체 그림을 반환한다.
    BufferedImage projectile() { return errorShot; }

    // 현재 공격 자세에 맞는 VS Code 보스 몸체 프레임을 고른다.
    MvpSprites.BossFrame body(GameSnapshot.MonsterAttack pose) {
        var time = MvpVscodeBossAttack.timeline(pose);
        if (time == null) { return null; }
        BufferedImage[] frames = time.pattern() == MvpVscodeBossAttack.Pattern.CABLE_SLAM
                && MvpVscodeBossAttack.leftArm(time.facing()) ? leftSlam : bodies.get(time.pattern());
        return new MvpSprites.BossFrame(frames[MvpVscodeBossAttack.bodyFrame(time)], 132);
    }

    // VS Code 보스 공격의 경고와 바닥 효과를 그린다.
    void paintGround(Graphics2D graphics, GameSnapshot.Monster monster, MvpRoomGrid.Size room) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.clipRect(0, 0, room.width(), room.height());
            for (var area : MvpVscodeBossAttack.ground(monster.attack(), monster.x(), monster.y())) {
                boolean slam = area.effect() == MvpVscodeBossAttack.Effect.SLAM_WARNING || area.effect() == MvpVscodeBossAttack.Effect.SLAM_WAVE;
                draw(g, ground.get(area.effect())[area.frame()], area.x(), area.y(), slam ? 28 : 84, slam ? 34 : 18);
            }
        } finally { g.dispose(); }
    }

    // 공격에 맞는 내려찍기나 휩쓸기 충격 효과를 그린다.
    void paintImpact(Graphics2D g, GameSnapshot.Monster monster) {
        var time = MvpVscodeBossAttack.timeline(monster.attack());
        if (time == null) { return; }
        int windup = time.pattern().windupTicks();
        if (time.elapsed() < windup || time.elapsed() >= windup + 2) { return; }
        if (time.pattern() == MvpVscodeBossAttack.Pattern.CABLE_SLAM) {
            draw(g, slamImpact, MvpVscodeBossAttack.impactX(monster.x(), time.facing()), MvpVscodeBossAttack.impactY(monster.y()), 16, 21);
        } else if (time.pattern() == MvpVscodeBossAttack.Pattern.CABLE_SWEEP) {
            double scale = MvpVscodeBossAttack.SPRITE_SCALE;
            draw(g, sweepImpact, monster.x() + (123 - 72) * scale, monster.y() + (115 - 82) * scale, 12, 17);
        }
    }

    // 기준점과 스프라이트 배율을 적용해 보스 효과를 그린다.
    private static void draw(Graphics2D g, BufferedImage image, double x, double y, int anchorX, int anchorY) {
        double scale = MvpVscodeBossAttack.SPRITE_SCALE;
        g.drawImage(image, (int) Math.round(x - anchorX * scale), (int) Math.round(y - anchorY * scale),
                (int) Math.round(image.getWidth() * scale), (int) Math.round(image.getHeight() * scale), null);
    }
}
