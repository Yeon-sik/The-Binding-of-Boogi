import java.util.ArrayList;
import java.util.List;

/** VS Code 보스의 공격 시간과 바닥 판정. 서버와 화면이 같은 타임라인을 사용한다. */
final class MvpVscodeBossAttack {
    static final String KIND_ID = "vscode";
    static final int MAX_HP = 400;
    static final double WALK_SPEED = 2.5;
    static final double STOP_DISTANCE = 110;
    static final double HIT_RADIUS = 43;
    static final double SPRITE_SCALE = 1.5;
    static final double FEET_OFFSET = (132 - 82) * SPRITE_SCALE;
    static final int SHOT_DAMAGE = MvpGameRules.PLAYER_HIT_DAMAGE;
    static final double SHOT_SPEED = 14.4;
    static final int SHOT_SIZE = 44;
    static final double SHOT_RADIUS = 9.6;
    static final int GROUND_DAMAGE = MvpGameRules.PLAYER_HIT_DAMAGE;
    static final int WINDUP_TICKS = 10;
    private static final int SLAM_WINDUP_TICKS = 18;
    private static final int SWEEP_WINDUP_TICKS = 14;
    static final int COOLDOWN_TICKS = 10;
    static final double SLAM_RANGE = 260;
    private static final int FRAME_STRIDE = 32;
    private static final int FIRST_WAIT = 16;
    private static final int SLAM_WAVE_TICKS = 6;
    private static final int SWEEP_FRAME_TICKS = 2;
    private static final int[] BODY_END_TICKS = {2, 4, 7, 10, 12, 15, 18};
    // slam/patterns/atlas.json의 아래쪽 부채꼴 원본. 첫 값은 50ms 틱 단위의 지연이다.
    private static final int[][] FAN = {
        {0, 0, 0},
        {1, -44, 37}, {1, 0, 58}, {1, 44, 37},
        {2, -89, 75}, {2, -49, 105}, {2, 0, 116}, {2, 49, 105}, {2, 89, 75},
        {3, -133, 112}, {3, -96, 145}, {3, -50, 167}, {3, 0, 174}, {3, 50, 167}, {3, 96, 145}, {3, 133, 112}
    };

    enum Pattern {
        ERROR_SHOT(18), CABLE_SLAM(27), CABLE_SWEEP(22);
        final int duration;
        // 공격 패턴별 지속 시간을 틱으로 보관한다.
        Pattern(int duration) { this.duration = duration; }
        // 공격별 준비 동작에 필요한 틱 수를 구한다.
        int windupTicks() {
            return switch (this) {
                case ERROR_SHOT -> WINDUP_TICKS;
                case CABLE_SLAM -> SLAM_WINDUP_TICKS;
                case CABLE_SWEEP -> SWEEP_WINDUP_TICKS;
            };
        }
    }
    enum Effect { SLAM_WARNING, SLAM_WAVE, SWEEP_WARNING, SWEEP_WAVE }
    record Timeline(Pattern pattern, GameSnapshot.Facing facing, int elapsed) { }
    record Shot(double x, double y, double dx, double dy, GameSnapshot.Facing facing) { }

    record Ground(Effect effect, double x, double y, int frame, boolean damaging) {
        // 공격이 피해를 주는 시점에 바닥 범위가 플레이어와 겹치는지 검사한다.
        boolean hits(int playerX, int playerY, int size) {
            if (!damaging) { return false; }
            if (effect == Effect.SLAM_WAVE) {
                double dx = x - Math.clamp(x, playerX, playerX + size);
                double dy = y - Math.clamp(y, playerY, playerY + size);
                double radius = 24 * SPRITE_SCALE;
                return dx * dx + dy * dy <= radius * radius;
            }
            // 휘두르기 파동의 진행 위치에 맞춘, 예고 테두리 안쪽의 판정 띠다.
            int[] front = {8, 24, 44};
            int[] back = {18, 40, 54};
            double halfWidth = 68 * SPRITE_SCALE;
            double top = y + front[frame] * SPRITE_SCALE;
            double bottom = y + back[frame] * SPRITE_SCALE;
            return playerX + size > x - halfWidth && playerX < x + halfWidth
                    && playerY + size > top && playerY < bottom;
        }
    }

    private long startedAt;
    private long readyAt;
    private Pattern pattern;
    private Pattern previousPattern;
    private int consecutiveAttacks;
    private GameSnapshot.Facing facing;
    private List<Shot> shots = List.of();

    // VS Code 보스가 등장한 이후의 첫 공격 대기 시간을 계산한다.
    MvpVscodeBossAttack(long spawnedAt) { readyAt = spawnedAt + FIRST_WAIT; }

    // 현재 틱에 공격 패턴이 실행 중인지 확인한다.
    boolean active(long tick) { return pattern != null && tick >= startedAt && tick - startedAt < pattern.duration; }

    // 준비가 끝난 보스가 목표 위치에 맞는 공격을 시작한다.
    boolean tryStart(long tick, int x, int y, double targetX, double targetY) {
        if (active(tick) || tick < readyAt) { return false; }
        Pattern next = choosePattern(x, y, targetX, targetY);
        if (next == previousPattern && consecutiveAttacks >= 2) {
            // 원거리에서는 닿지 않는 바닥 공격 대신 접근해 다른 공격의 거리를 만든다.
            if (next == Pattern.ERROR_SHOT) { return false; }
            next = next == Pattern.CABLE_SWEEP ? Pattern.CABLE_SLAM : Pattern.ERROR_SHOT;
        }
        consecutiveAttacks = next == previousPattern ? consecutiveAttacks + 1 : 1;
        previousPattern = next;
        pattern = next;
        double dx = targetX - x;
        double dy = targetY - y;
        facing = pattern == Pattern.CABLE_SWEEP ? GameSnapshot.Facing.DOWN
                : Math.abs(dx) > Math.abs(dy) ? (dx < 0 ? GameSnapshot.Facing.LEFT : GameSnapshot.Facing.RIGHT)
                : dy < 0 ? GameSnapshot.Facing.UP : GameSnapshot.Facing.DOWN;
        if (pattern == Pattern.ERROR_SHOT) {
            double angle = Math.atan2(dy, dx);
            var volley = new ArrayList<Shot>(3);
            for (int offset : new int[] {-15, 0, 15}) {
                double spread = angle + Math.toRadians(offset);
                volley.add(new Shot(x, y, Math.cos(spread) * SHOT_SPEED, Math.sin(spread) * SHOT_SPEED, facing));
            }
            shots = List.copyOf(volley);
        } else { shots = List.of(); }
        startedAt = tick;
        readyAt = tick + pattern.duration + COOLDOWN_TICKS;
        return true;
    }

    // 목표의 방향과 거리에 따라 쓸기, 내려찍기 또는 발사를 고른다.
    static Pattern choosePattern(int x, int y, double targetX, double targetY) {
        double forward = targetY - impactY(y);
        if (Math.abs(targetX - x) <= 64 * SPRITE_SCALE && forward >= 0 && forward <= 64 * SPRITE_SCALE) {
            return Pattern.CABLE_SWEEP;
        }
        return Math.hypot(targetX - x, targetY - y) <= SLAM_RANGE ? Pattern.CABLE_SLAM : Pattern.ERROR_SHOT;
    }

    // 오류 발사체를 내보내는 틱에 준비한 발사체들을 반환한다.
    List<Shot> releasedAt(long tick) {
        return active(tick) && pattern == Pattern.ERROR_SHOT && tick - startedAt == WINDUP_TICKS ? shots : List.of();
    }

    // 공격 패턴과 경과 틱을 공개 공격 자세로 만든다.
    GameSnapshot.MonsterAttack pose(long tick) {
        if (!active(tick)) { return null; }
        // frame은 몬스터별 타임라인 인덱스다. 기존 facing/frame 두 필드로 동작과 50ms 진행을 전달한다.
        return new GameSnapshot.MonsterAttack(facing, pattern.ordinal() * FRAME_STRIDE + (int) (tick - startedAt));
    }

    // 공개 공격 자세에 담긴 패턴과 진행 시간을 복원한다.
    static Timeline timeline(GameSnapshot.MonsterAttack pose) {
        if (pose == null) { return null; }
        int pattern = pose.frame() / FRAME_STRIDE;
        int elapsed = pose.frame() % FRAME_STRIDE;
        if (pattern >= Pattern.values().length || elapsed >= Pattern.values()[pattern].duration) { return null; }
        return new Timeline(Pattern.values()[pattern], pose.facing(), elapsed);
    }

    // 공격 시간과 준비 동작 길이에 맞는 몸체 프레임을 구한다.
    static int bodyFrame(Timeline time) {
        int extraWindup = time.pattern().windupTicks() - WINDUP_TICKS;
        for (int frame = 0; frame < BODY_END_TICKS.length - 1; frame++) {
            // 근접 공격은 준비 자세를 더 유지하고, 공격 모션부터 실제 피해와 함께 진행한다.
            int end = BODY_END_TICKS[frame] + (frame >= 3 ? extraWindup : 0);
            if (time.elapsed() < end) { return frame; }
        }
        return BODY_END_TICKS.length - 1;
    }

    // 공격 방향에 해당하는 팔이 왼쪽 팔인지 확인한다.
    static boolean leftArm(GameSnapshot.Facing facing) {
        return facing == GameSnapshot.Facing.UP || facing == GameSnapshot.Facing.LEFT;
    }

    // 사용하는 팔의 방향에서 공격 충격점의 가로 좌표를 구한다.
    static double impactX(int x, GameSnapshot.Facing facing) {
        return x + ((leftArm(facing) ? 24 : 119) - 72) * SPRITE_SCALE;
    }

    // 보스 위치에서 바닥 충격점의 세로 좌표를 구한다.
    static double impactY(int y) { return y + (127 - 82) * SPRITE_SCALE; }

    // 현재 공격 자세로 바닥 효과의 위치, 범위와 피해 시점을 계산한다.
    static List<Ground> ground(GameSnapshot.MonsterAttack pose, int x, int y) {
        Timeline time = timeline(pose);
        if (time == null || time.pattern() == Pattern.ERROR_SHOT) { return List.of(); }
        int elapsed = time.elapsed();
        int windup = time.pattern().windupTicks();
        if (time.pattern() == Pattern.CABLE_SWEEP) {
            if (elapsed >= windup + 3 * SWEEP_FRAME_TICKS) { return List.of(); }
            boolean warning = elapsed < windup;
            int frame = warning ? elapsed * 2 / windup : (elapsed - windup) / SWEEP_FRAME_TICKS;
            return List.of(new Ground(warning ? Effect.SWEEP_WARNING : Effect.SWEEP_WAVE, x, impactY(y), frame, !warning));
        }
        int ux = switch (time.facing()) { case LEFT -> -1; case RIGHT -> 1; default -> 0; };
        int uy = switch (time.facing()) { case UP -> -1; case DOWN -> 1; default -> 0; };
        var effects = new ArrayList<Ground>(FAN.length);
        for (int[] point : FAN) {
            int local = elapsed - point[0];
            if (local < 0 || local >= windup + SLAM_WAVE_TICKS) { continue; }
            double px = impactX(x, time.facing()) + (point[1] * uy + point[2] * ux) * SPRITE_SCALE;
            double py = impactY(y) + (point[2] * uy - point[1] * ux) * SPRITE_SCALE;
            boolean warning = local < windup;
            int frame = warning ? local * 2 / windup : local - windup;
            effects.add(new Ground(warning ? Effect.SLAM_WARNING : Effect.SLAM_WAVE, px, py, frame, !warning));
        }
        return List.copyOf(effects);
    }
}
