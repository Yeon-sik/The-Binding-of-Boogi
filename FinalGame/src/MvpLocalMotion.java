/** EDT 전용. 키를 누른 동안에는 독립적인 물리 시계를 사용하고, 서버와 의미 있게 어긋난 거리만 보정한다. */
final class MvpLocalMotion {
    private static final long TICK = MvpGameRules.TICK_NANOS;
    private static final long HORIZON = MvpGameRules.INPUT_TTL * TICK;
    private static final double WIRE_MARGIN = 2 * MvpGameRules.MOVE_SPEED;
    private final MvpRoomGrid.Size room;
    private final MvpRoomTemplate template;
    private MvpWalkVelocity velocity = MvpWalkVelocity.STOP;
    private double x, y, stepX, stepY, errorX, errorY;
    private int serverX, serverY, dx, dy;
    private long receivedAt, sampledAt, inputChangedAt, lastServerMoveAt, remaining;
    private boolean serverStopped;
    private double moveSpeed = MvpGameRules.MOVE_SPEED;

    MvpLocalMotion(double x, double y, GameSnapshot.Player player, MvpRoomGrid.Size room,
            MvpRoomTemplate template, long receivedAt, long now) {
        this.x = x;
        this.y = y;
        this.room = room;
        this.template = template;
        serverX = player.x();
        serverY = player.y();
        this.receivedAt = receivedAt;
        sampledAt = now;
        moveSpeed = MvpItemCatalog.stats(player.items()).moveSpeed();
    }

    void input(int nextX, int nextY, long now) {
        if (dx == nextX && dy == nextY) { return; }
        advance(now);
        dx = nextX;
        dy = nextY;
        inputChangedAt = now;
        serverStopped = false;
        remaining = 0;
        errorX = errorY = 0;
    }

    void confirm(GameSnapshot.Player player, long now) {
        advance(now);
        moveSpeed = MvpItemCatalog.stats(player.items()).moveSpeed();
        if (serverX != player.x() || serverY != player.y()) { lastServerMoveAt = now; }
        serverStopped = (dx != 0 || dy != 0) && now - Math.max(lastServerMoveAt, inputChangedAt) >= HORIZON;
        serverX = player.x();
        serverY = player.y();
        receivedAt = now;
        // 수신 시각은 서버의 이동 시각이 아니다. 정상적인 전송 지연으로 매 틱 감속하지 않는다.
        double gapX = serverX - x, gapY = serverY - y;
        double distance = Math.hypot(gapX, gapY);
        double excess = distance > WIRE_MARGIN ? 1 - WIRE_MARGIN / distance : 0;
        errorX = gapX * excess;
        errorY = gapY * excess;
    }

    void advance(long now) {
        if (now <= sampledAt) { return; }
        long elapsed = now - sampledAt;
        long time = Math.max(0, Math.min(now, receivedAt + HORIZON) - sampledAt);
        sampledAt = now;
        while (time > 0 && !serverStopped) {
            if (remaining == 0) { beginStep(); }
            long part = Math.min(time, remaining);
            double fraction = (double) part / TICK;
            move(stepX * fraction, stepY * fraction);
            remaining -= part;
            time -= part;
        }
        boolean settling = serverStopped || dx == 0 && dy == 0 && now - inputChangedAt >= 2 * TICK;
        if (settling) {
            errorX = serverX - x;
            errorY = serverY - y;
        }
        if (settling || now <= receivedAt + HORIZON) {
            double blend = -Math.expm1(-elapsed / (double) (2 * TICK));
            move(errorX * blend, errorY * blend);
            errorX *= 1 - blend;
            errorY *= 1 - blend;
        }
    }

    private void beginStep() {
        velocity = velocity.next(dx, dy, room.equals(MvpRoomGrid.DUNGEON), moveSpeed);
        int size = MvpGameRules.PLAYER_SIZE;
        int vx = (int) velocity.x(), vy = (int) velocity.y();
        double nextX = Math.clamp(x + vx, 0, room.width() - size);
        double nextY = Math.clamp(y + vy, 0, room.height() - size);
        if (template.blocksMovement(nextX, y, size)) { nextX = x; }
        if (template.blocksMovement(nextX, nextY, size)) { nextY = y; }
        stepX = nextX - x;
        stepY = nextY - y;
        velocity = velocity.hitWall(Math.abs(stepX - vx) > 0.001, Math.abs(stepY - vy) > 0.001);
        remaining = TICK;
    }

    private void move(double deltaX, double deltaY) {
        int size = MvpGameRules.PLAYER_SIZE;
        double nextX = Math.clamp(x + deltaX, 0, room.width() - size);
        double nextY = Math.clamp(y + deltaY, 0, room.height() - size);
        if (!template.blocksMovement(nextX, y, size)) { x = nextX; }
        if (!template.blocksMovement(x, nextY, size)) { y = nextY; }
    }

    int x() { return (int) Math.round(x); }
    int y() { return (int) Math.round(y); }
}
