/** Independent locomotion and attack clocks. Owned by the Swing EDT. */
public final class PlayerAnimation {
    public enum Facing {
        DOWN("down"), LEFT("left"), RIGHT("right"), UP("up");
        private final String asset;
        // 방향에 해당하는 스프라이트 파일 이름을 보관한다.
        Facing(String asset) { this.asset = asset; }
        // 현재 방향에 해당하는 에셋 이름을 반환한다.
        public String asset() { return asset; }
        // 이동 벡터에서 더 큰 축을 기준으로 바라볼 방향을 정한다.
        public static Facing of(int dx, int dy) {
            if (Math.abs(dx) > Math.abs(dy)) { return dx < 0 ? LEFT : RIGHT; }
            return dy < 0 ? UP : DOWN;
        }
    }
    public record Pose(Facing facing, int walkFrame, int attackFrame) { }
    private static final long WALK_FRAME = 120_000_000L;
    private static final long[] ATTACK_ENDS = {40_000_000L, 100_000_000L, 180_000_000L, 280_000_000L};
    private Facing facing = Facing.DOWN;
    private Facing movementFacing;
    private Facing attackFacing = Facing.DOWN;
    private Facing aim;
    private boolean moving;
    private boolean sampled;
    private boolean attacking;
    private long sampledAt;
    private long walkTime;
    private long attackAt;

    // 이동 시작과 방향 변경을 걷기 애니메이션에 반영한다.
    public void movement(int dx, int dy, long now) {
        advance(now);
        boolean next = dx != 0 || dy != 0;
        if (next && !moving) { walkTime = 0; }
        Facing direction = next ? Facing.of(dx, dy) : null;
        // Repeated movement samples keep the gait running without undoing a turn to attack.
        if (direction != null && direction != movementFacing) { facing = direction; }
        movementFacing = direction;
        moving = next;
    }

    // 조준 방향이 바뀌면 캐릭터가 바라보는 방향을 갱신한다.
    public void aim(Facing direction) {
        if (direction != null && direction != aim) { facing = direction; }
        aim = direction;
    }

    // 걷기 흐름을 이어가면서 지정한 방향으로 공격 자세를 시작한다.
    public void attack(Facing direction, long now) {
        advance(now);
        attackFacing = direction;
        facing = direction;
        attackAt = now;
        attacking = true;
        // Never rewind the gait when a shot starts or its direction changes.
    }

    // 현재 시간에 맞는 걷기와 공격 자세를 계산한다.
    public Pose pose(long now) {
        advance(now);
        int attackFrame = -1;
        if (attacking) {
            long elapsed = Math.max(0, now - attackAt);
            for (int i = 0; i < ATTACK_ENDS.length; i++) {
                if (elapsed < ATTACK_ENDS[i]) { attackFrame = i; break; }
            }
            if (attackFrame < 0) { attacking = false; }
        }
        Facing displayedFacing = attackFrame >= 0 ? attackFacing : aim != null ? aim : facing;
        return new Pose(displayedFacing, moving ? (int) (walkTime / WALK_FRAME % 4) : -1, attackFrame);
    }

    // 이동 중에 흐른 시간을 걷기 애니메이션에 누적한다.
    private void advance(long now) {
        if (sampled && moving) { walkTime += Math.max(0, now - sampledAt); }
        sampled = true;
        sampledAt = now;
    }
}
