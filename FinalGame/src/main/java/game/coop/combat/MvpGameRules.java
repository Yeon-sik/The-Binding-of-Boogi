import java.util.List;

/** B의 MVP 전투 설정. v5 GameRules와 분리하며 경기 시작 때 정의를 확정한다. */
public final class MvpGameRules {
    // 선형 전투와 고정 방에서 사용한 기본 영역.
    public static final int WIDTH = 720;
    public static final int HEIGHT = 420;
    public static final int PLAYER_SIZE = 28;
    public static final int GOLD_X = 240;
    public static final int GOLD_Y = 114;
    public static final int GOLD_RADIUS = 10;
    public static final long TEST_GOLD = 10;
    // 한성냥의 발사점과 화면의 발 기준을 같은 스프라이트 배율로 계산한다.
    static final double ACTOR_SPRITE_SCALE = 1.5;
    static final int MONSTER_FEET_OFFSET = 14;
    static final int MONSTER_SPRITE_FOOT_Y = 58;
    public static final int MOVE_SPEED = 16;
    static final long TICK_NANOS = 50_000_000L;
    static final double MOVE_ACCELERATION_FACTOR = 0.75;
    static final double MOVE_BRAKING_FACTOR = 0.6;
    static final double MOVE_MAX_TURN_DELTA = 10;
    public static final int INPUT_TTL = 6;
    // 반 칸이 1 HP다. 시작 체력은 온전한 등껍질 세 칸이다.
    public static final int HEALTH_PER_SHELL = 2;
    public static final int PLAYER_HP = 6;
    public static final int PLAYER_HIT_DAMAGE = 1;
    public static final int MONSTER_HP = 40;
    public static final int SHOT_DAMAGE = 20;
    public static final int SHOT_COOLDOWN = 6;
    public static final int CONTACT_DAMAGE = PLAYER_HIT_DAMAGE;
    public static final int HURT_COOLDOWN = 20;
    public static final int TRANSITION_TICKS = 40;
    public static final int MAX_BULLETS = GameSnapshot.MAX_BULLETS;
    public static final double BULLET_SPEED = 22;
    public static final double HIT_RADIUS = 17;
    public static final double CONTACT_RADIUS = 28;
    static final String CHASER = "chaser";
    static final String CHICKEN = "chicken";

    /** 스테이지의 기본 몬스터 위치와 추적 속도. */
    public record Stage(String id, int monsterX, int monsterY, double monsterSpeed) { }

    private static final List<Stage> STAGES = List.of(
            new Stage("stage-1", 500, 114, 1.8),
            new Stage("stage-2", 600, 240, 2.0));

    private MvpGameRules() { }

    // 몬스터 종류에 해당하는 피격 반경을 반환한다.
    static double monsterHitRadius(String kind) {
        if (MvpClaudeBossAttack.KIND_ID.equals(kind)) { return MvpClaudeBossAttack.HIT_RADIUS; }
        return MvpVscodeBossAttack.KIND_ID.equals(kind) ? MvpVscodeBossAttack.HIT_RADIUS : HIT_RADIUS;
    }

    // 스테이지 정의 ID로 스테이지 설정을 찾아 반환한다.
    static Stage stage(String id) {
        return STAGES.stream().filter(stage -> stage.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown MVP stage: " + id));
    }
}
