import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** 클로드의 두 페이즈, 공격 시간과 피해 영역. 화면도 이 계산을 그대로 사용한다. */
final class MvpClaudeBossAttack {
    static final String KIND_ID = "claude";
    static final int MAX_HP = 600;
    static final double SPRITE_SCALE = 1.5;
    static final double HIT_RADIUS = 40;
    static final double FEET_OFFSET = (132 - 78) * SPRITE_SCALE;
    static final double STOP_DISTANCE = 150;
    static final int PAPER_DAMAGE = MvpGameRules.PLAYER_HIT_DAMAGE;
    static final double PAPER_SPEED = 12;
    static final double AWAKENED_PAPER_SPEED = 14.4;
    static final int PAPER_WIDTH = 44;
    static final int PAPER_HEIGHT = 33;
    static final double PAPER_RADIUS = 7.2;
    static final int BEAM_DAMAGE = MvpGameRules.PLAYER_HIT_DAMAGE;
    static final int SLAM_DAMAGE = MvpGameRules.PLAYER_HIT_DAMAGE;
    static final int DEATH_DURATION_MS = 880;
    static final int PAPER_RELEASE_TICK = 18;
    static final int BEAM_HIT_FRAME = 5;
    static final int SLAM_HIT_TICK = 17;
    private static final int STRIDE = 64;
    private static final int PHASE_TWO = 512;
    private static final int COOLDOWN = 14;
    private static final int[] PAPER_END_MS = {120, 260, 410, 580, 780, 870, 950, 1110, 1370};
    private static final int[] BEAM_END_MS = {120, 260, 420, 590, 770, 820, 920, 1060, 1190, 1290, 1430, 1710};
    private static final int[] SLAM_END_MS = {110, 240, 390, 560, 790, 840, 910, 1000, 1100, 1220, 1370, 1620};
    private static final int[] TRANSFORM_END_MS = {160, 320, 490, 660, 840, 910, 1030, 1170, 1310, 1450, 1570, 1700};
    private static final int[][] BEAM_PROFILES = {
        {10,15,18,15,17,19,17,14,18,16,13,15,12,10,6,4},
        {9,13,15,13,14,15,14,12,15,15,12,14,11,8,6,3},
        {8,12,13,12,14,12,13,11,14,12,13,10,12,8,6,3},
        {8,11,12,10,12,13,11,12,12,10,11,12,10,8,5,3}
    };

    enum Pattern {
        IDLE(64), PAPER(28), BEAM(35), SLAM_PLUS(33), SLAM_X(33), TRANSFORM(34);
        final int duration;
        // 패턴별 지속 시간을 틱으로 저장한다.
        Pattern(int duration) { this.duration = duration; }
        // 패턴이 십자 또는 대각선 내려찍기인지 확인한다.
        boolean slam() { return this == SLAM_PLUS || this == SLAM_X; }
    }
    record Timeline(Pattern pattern, GameSnapshot.Facing facing, int elapsed, boolean phaseTwo) { }
    record Shot(double x, double y, double dx, double dy, GameSnapshot.Facing facing) { }
    record Pulse(double x, double y, int frame, boolean damaging, boolean center) {
        // 내려찍기 파동이 피해를 줄 때 플레이어 범위에 닿는지 검사한다.
        boolean hits(int x, int y, int size) {
            if (!damaging) { return false; }
            double dx = this.x - Math.clamp(this.x, x, x + size);
            double dy = this.y - Math.clamp(this.y, y, y + size);
            double radius = (center ? 44 : 24) * SPRITE_SCALE;
            return dx * dx + dy * dy <= radius * radius;
        }
    }
    record Beam(double x, double y, GameSnapshot.Facing facing, int frame, boolean damaging) {
        // 현재 광선 프레임의 길이를 구한다.
        double length() { return (frame == 5 ? 92 : 190) * SPRITE_SCALE; }
        // 현재 광선 프레임의 반폭을 구한다.
        double halfWidth() {
            // 예고는 폭이 넓어져도 피해가 없고, 광선은 원본의 최대 반폭 안쪽으로 판정한다.
            return 18 * SPRITE_SCALE;
        }
        // 피해가 활성화된 광선의 윤곽과 플레이어 영역이 겹치는지 검사한다.
        boolean hits(int px, int py, int size) {
            if (!damaging) { return false; }
            int[] profile = BEAM_PROFILES[frame - 5];
            boolean vertical = dx(facing) == 0;
            for (int segment = 0; segment < profile.length - 1; segment++) {
                double near = Math.round(length() / SPRITE_SCALE * segment / 15) * SPRITE_SCALE;
                double far = Math.round(length() / SPRITE_SCALE * (segment + 1) / 15) * SPRITE_SCALE;
                int first = Math.min(18, segment == 0 ? 4 : segment == 1 ? 7 : profile[segment]);
                int next = Math.min(18, segment == 0 ? 7 : profile[segment + 1]);
                double width = Math.min(first, next) * SPRITE_SCALE;
                double ax = x + dx(facing) * near, bx = x + dx(facing) * far;
                double ay = y + dy(facing) * near, by = y + dy(facing) * far;
                double left = vertical ? x - width : Math.min(ax, bx);
                double right = vertical ? x + width : Math.max(ax, bx);
                double top = vertical ? Math.min(ay, by) : y - width;
                double bottom = vertical ? Math.max(ay, by) : y + width;
                if (px + size > left && px < right && py + size > top && py < bottom) { return true; }
            }
            return false;
        }
    }

    private long startedAt;
    private long readyAt;
    private Pattern pattern = Pattern.IDLE;
    private GameSnapshot.Facing facing = GameSnapshot.Facing.DOWN;
    private boolean phaseTwo;
    private boolean cleanAttacks;
    private final Random random;
    private Pattern followUp;
    private Pattern previousAction;
    private int consecutiveAttacks;
    private List<Shot> shots = List.of();

    // 등장 후 첫 공격을 기다릴 시간과 패턴 난수를 설정한다.
    MvpClaudeBossAttack(long spawnedAt, long seed) {
        readyAt = spawnedAt + 20;
        random = new Random(seed);
    }

    // 공격 패턴이 현재 틱에 계속 실행 중인지 확인한다.
    boolean active(long tick) { return pattern != Pattern.IDLE && tick >= startedAt && tick - startedAt < pattern.duration; }
    // 변신 중이라 현재 틱에 피해를 받지 않는지 확인한다.
    boolean invulnerable(long tick) { return pattern == Pattern.TRANSFORM && active(tick); }
    // 현재 단계에 따라 클로드의 이동 속도를 반환한다.
    double walkSpeed() { return phaseTwo ? 2.8 : 2.4; }

    // 체력이 절반 이하로 떨어지면 두 번째 단계 변신을 시작한다.
    boolean startSecondPhase(long tick, int hp) {
        if (phaseTwo || hp <= 0 || hp > MAX_HP / 2) { return false; }
        phaseTwo = true;
        pattern = Pattern.TRANSFORM;
        startedAt = tick;
        readyAt = tick + Pattern.TRANSFORM.duration + COOLDOWN;
        shots = List.of();
        followUp = null;
        previousAction = null;
        consecutiveAttacks = 0;
        cleanAttacks = true;
        return true;
    }

    // 이전 단계 공격 정리 요청을 한 번만 꺼낸다.
    boolean takeAttackCleanup() {
        boolean result = cleanAttacks;
        cleanAttacks = false;
        return result;
    }

    // 공격 대기 시간이 끝나면 현재 상태에 맞는 공격을 시작한다.
    boolean tryStart(long tick, int x, int y, double targetX, double targetY) {
        if (active(tick) || tick < readyAt) { return false; }
        if (followUp != null) {
            // 첫 모션 직후 같은 자리에서 반대 배치를 이어간다. 대상이 멀어져도 두 번째 타격은 취소하지 않는다.
            pattern = followUp;
            followUp = null;
            startedAt = tick;
            readyAt = tick + pattern.duration + COOLDOWN;
            return true;
        }
        Pattern next = choosePattern(x, y, targetX, targetY);
        if (next == previousAction && consecutiveAttacks >= 2) {
            // 쪽지만 닿는 위치라면 먼저 접근한다. 광선·내려찍기의 대체 공격은 쪽지다.
            if (next == Pattern.PAPER) { return false; }
            next = Pattern.PAPER;
        }
        consecutiveAttacks = next == previousAction ? consecutiveAttacks + 1 : 1;
        previousAction = next;
        // +와 X는 같은 내려찍기로 센다. 예약된 두 번째 타격은 위에서 처리하므로 한 묶음이다.
        pattern = next;
        if (pattern.slam()) {
            pattern = random.nextBoolean() ? Pattern.SLAM_PLUS : Pattern.SLAM_X;
            if (phaseTwo) { followUp = pattern == Pattern.SLAM_PLUS ? Pattern.SLAM_X : Pattern.SLAM_PLUS; }
        }
        double vx = targetX - x;
        double vy = targetY - y;
        facing = Math.abs(vx) > Math.abs(vy) ? (vx < 0 ? GameSnapshot.Facing.LEFT : GameSnapshot.Facing.RIGHT)
                : vy < 0 ? GameSnapshot.Facing.UP : GameSnapshot.Facing.DOWN;
        shots = pattern == Pattern.PAPER ? paperVolley(x, y, targetX, targetY, facing, phaseTwo) : List.of();
        startedAt = tick;
        readyAt = tick + pattern.duration + (followUp == null ? COOLDOWN : 0);
        return true;
    }

    // 목표 거리와 위치에서 내려찍기, 광선 또는 쪽지 던지기를 고른다.
    static Pattern choosePattern(int x, int y, double targetX, double targetY) {
        if (Math.hypot(targetX - x, targetY - y) <= 190) { return Pattern.SLAM_PLUS; }
        GameSnapshot.Facing aim = Math.abs(targetX - x) > Math.abs(targetY - y)
                ? targetX < x ? GameSnapshot.Facing.LEFT : GameSnapshot.Facing.RIGHT
                : targetY < y ? GameSnapshot.Facing.UP : GameSnapshot.Facing.DOWN;
        Beam line = new Beam(eyeX(x, aim, 5), eyeY(y, aim, 5), aim, 6, true);
        return line.hits((int) Math.round(targetX) - 14, (int) Math.round(targetY) - 14, 28) ? Pattern.BEAM : Pattern.PAPER;
    }

    // 목표 방향과 현재 단계에 맞춰 부채꼴 쪽지 발사체를 만든다.
    private static List<Shot> paperVolley(int x, int y, double tx, double ty, GameSnapshot.Facing facing, boolean second) {
        int[] angles = second ? new int[] {-32, -16, 0, 16, 32} : new int[] {-22, 0, 22};
        double speed = second ? AWAKENED_PAPER_SPEED : PAPER_SPEED;
        double angle = Math.atan2(ty - y, tx - x);
        var result = new ArrayList<Shot>(angles.length);
        for (int i = 0; i < angles.length; i++) {
            double turn = angle + Math.toRadians(angles[i]);
            // 1페이즈의 양쪽 쪽지는 원본 아틀라스의 손 위치에서 출발한다.
            double ox = second ? 0 : (i - 1) * 16 * SPRITE_SCALE;
            double oy = second ? 0 : (i == 1 ? -2 : 4) * SPRITE_SCALE;
            result.add(new Shot(x + ox, y + oy, Math.cos(turn) * speed, Math.sin(turn) * speed, facing));
        }
        return List.copyOf(result);
    }

    // 쪽지 발사 시점인 틱에 발사체 목록을 반환한다.
    List<Shot> releasedAt(long tick) {
        return active(tick) && pattern == Pattern.PAPER && tick - startedAt == PAPER_RELEASE_TICK ? shots : List.of();
    }

    // 진행 중인 패턴, 방향과 경과 틱을 공개 공격 자세로 만든다.
    GameSnapshot.MonsterAttack pose(long tick) {
        Pattern current = active(tick) ? pattern : Pattern.IDLE;
        int elapsed = active(tick) ? (int) (tick - startedAt) : (int) (tick % 64);
        return new GameSnapshot.MonsterAttack(facing, (phaseTwo ? PHASE_TWO : 0) + current.ordinal() * STRIDE + elapsed);
    }

    // 공개 공격 자세에서 패턴과 경과 시간을 복원한다.
    static Timeline timeline(GameSnapshot.MonsterAttack pose) {
        if (pose == null || pose.frame() >= PHASE_TWO * 2) { return null; }
        boolean second = pose.frame() >= PHASE_TWO;
        int value = pose.frame() % PHASE_TWO;
        int type = value / STRIDE;
        int elapsed = value % STRIDE;
        if (type >= Pattern.values().length || elapsed >= Pattern.values()[type].duration
                || !second && type == Pattern.TRANSFORM.ordinal()) { return null; }
        return new Timeline(Pattern.values()[type], pose.facing(), elapsed, second);
    }

    // 패턴과 경과 틱으로 클로드 몸체 이미지의 프레임을 고른다.
    static int bodyFrame(Timeline time) {
        int[] ends = switch (time.pattern()) {
            case PAPER -> PAPER_END_MS;
            case BEAM -> BEAM_END_MS;
            case SLAM_PLUS, SLAM_X -> SLAM_END_MS;
            case TRANSFORM -> TRANSFORM_END_MS;
            case IDLE -> throw new IllegalArgumentException("Idle uses its looping animation");
        };
        int elapsed = time.elapsed() * 50;
        for (int i = 0; i < ends.length - 1; i++) { if (elapsed < ends[i]) { return i; } }
        return ends.length - 1;
    }

    // 현재 공격 자세에서 광선의 시작점, 방향과 피해 여부를 구한다.
    static Beam beam(GameSnapshot.MonsterAttack pose, int x, int y) {
        var time = timeline(pose);
        if (time == null || time.pattern() != Pattern.BEAM) { return null; }
        int frame = bodyFrame(time);
        if (frame < 2 || frame > 9) { return null; }
        return new Beam(eyeX(x, time.facing(), frame), eyeY(y, time.facing(), frame), time.facing(), frame, frame >= BEAM_HIT_FRAME && frame <= 8);
    }

    // 방향과 공격 프레임에 따른 눈의 가로 위치를 계산한다.
    static double eyeX(int x, GameSnapshot.Facing facing, int frame) {
        int px = 63;
        if (facing == GameSnapshot.Facing.LEFT) { px = frame >= 2 && frame <= 9 ? 49 : frame == 1 || frame == 10 ? 56 : 63; }
        if (facing == GameSnapshot.Facing.RIGHT) { px = frame >= 2 && frame <= 9 ? 77 : frame == 1 || frame == 10 ? 70 : 63; }
        return x + (px - 64) * SPRITE_SCALE;
    }

    // 방향과 공격 프레임에 따른 눈의 세로 위치를 계산한다.
    static double eyeY(int y, GameSnapshot.Facing facing, int frame) {
        int py = switch (facing) {
            case DOWN -> frame >= 2 && frame <= 9 ? 46 : frame == 1 ? 43 : frame == 10 ? 45 : 42;
            case LEFT, RIGHT -> frame >= 2 && frame <= 9 ? 38 : frame == 1 ? 39 : frame == 10 ? 41 : 42;
            case UP -> frame >= 2 && frame <= 9 ? 28 : frame == 1 ? 34 : frame == 10 ? 36 : 42;
        };
        return y + (py - 78) * SPRITE_SCALE;
    }

    // 내려찍기 패턴의 시점에 맞춰 중심과 바깥 파동을 만든다.
    static List<Pulse> pulses(GameSnapshot.MonsterAttack pose, int x, int y) {
        var time = timeline(pose);
        if (time == null || time.pattern() != Pattern.SLAM_PLUS && time.pattern() != Pattern.SLAM_X) { return List.of(); }
        var result = new ArrayList<Pulse>(13);
        double feet = y + FEET_OFFSET;
        int local = time.elapsed();
        // 중심은 원본 양손 이펙트, 바깥쪽 열두 곳은 작은 파동을 사용한다.
        if (local >= 5 && local < 28) {
            result.add(new Pulse(x, feet, bodyFrame(time), local >= SLAM_HIT_TICK, true));
        }
        for (int ring = 1; ring <= 3; ring++) {
            local = time.elapsed() - ring * 2;
            if (local < 5 || local >= 25) { continue; }
            boolean hit = local >= SLAM_HIT_TICK;
            int frame = hit ? 2 + Math.min(4, (local - SLAM_HIT_TICK) * 50 / 80) : Math.min(1, (local - 5) * 50 / 300);
            for (int direction = 0; direction < 4; direction++) {
                int ox;
                int oy;
                if (time.pattern() == Pattern.SLAM_X) {
                    int offset = ring == 3 ? 110 : ring * 37;
                    ox = direction == 0 || direction == 3 ? offset : -offset;
                    oy = direction < 2 ? offset : -offset;
                } else {
                    ox = direction == 0 ? ring * 52 : direction == 2 ? -ring * 52 : 0;
                    oy = direction == 1 ? ring * 52 : direction == 3 ? -ring * 52 : 0;
                }
                result.add(new Pulse(x + ox * SPRITE_SCALE, feet + oy * SPRITE_SCALE, frame, hit, false));
            }
        }
        return List.copyOf(result);
    }

    // 공개 자세가 대기 상태를 나타내는지 확인한다.
    static boolean idle(GameSnapshot.MonsterAttack pose) {
        var time = timeline(pose);
        return time != null && time.pattern() == Pattern.IDLE;
    }
    // 바라보는 방향의 가로 이동 성분을 구한다.
    static int dx(GameSnapshot.Facing facing) { return facing == GameSnapshot.Facing.LEFT ? -1 : facing == GameSnapshot.Facing.RIGHT ? 1 : 0; }
    // 바라보는 방향의 세로 이동 성분을 구한다.
    static int dy(GameSnapshot.Facing facing) { return facing == GameSnapshot.Facing.UP ? -1 : facing == GameSnapshot.Facing.DOWN ? 1 : 0; }
}
