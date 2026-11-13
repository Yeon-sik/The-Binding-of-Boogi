import java.util.List;

/** B의 MVP 전투 설정. v5 GameRules와 분리하며 경기 시작 때 정의를 확정한다. */
public final class MvpGameRules {
    public static final int WIDTH = 720;
    public static final int HEIGHT = 420;
    public static final int PLAYER_SIZE = 28;
    public static final int MOVE_SPEED = 16;
    public static final int INPUT_TTL = 6;
    public static final int PLAYER_HP = 100;
    public static final int MONSTER_HP = 40;
    public static final int SHOT_DAMAGE = 20;
    public static final int SHOT_COOLDOWN = 6;
    public static final int CONTACT_DAMAGE = 10;
    public static final int HURT_COOLDOWN = 20;
    public static final int TRANSITION_TICKS = 40;
    public static final int MAX_BULLETS = 32;
    public static final double BULLET_SPEED = 22;
    public static final double HIT_RADIUS = 17;
    public static final double CONTACT_RADIUS = 28;
    public static final int GOLD_X = 240;
    public static final int GOLD_Y = 114;
    public static final int GOLD_RADIUS = 10;
    public static final long TEST_GOLD = 10;

    /** 한 종류의 추적 몬스터를 스테이지마다 한 마리 배치한다. */
    public record Stage(String id, int monsterX, int monsterY, double monsterSpeed) { }

    private static final List<Stage> STAGES = List.of(
            new Stage("stage-1", 500, 114, 1.8),
            new Stage("stage-2", 600, 240, 2.0));

    private MvpGameRules() { }

    static Stage stage(String id) {
        return STAGES.stream().filter(stage -> stage.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown MVP stage: " + id));
    }
}
