/** 서버 좌표 주변에서 내 캐릭터의 표시 위치만 키 입력에 따라 움직인다. */
final class MvpLocalMotion {
    private static final int LEAD_TICKS = 3;
    private final MvpRoomGrid.Size room;
    private final MvpRoomTemplate template;
    private double x, y;
    private int serverX, serverY;
    private int dx, dy;
    private long receivedAt, sampledAt;
    private long inputChangedAt;
    private int releaseDx, releaseDy;

    MvpLocalMotion(double x, double y, GameSnapshot.Player player, MvpRoomGrid.Size room,
            MvpRoomTemplate template, long receivedAt, long now) {
        this.x = x;
        this.y = y;
        this.room = room;
        this.template = template;
        this.serverX = player.x();
        this.serverY = player.y();
        this.receivedAt = receivedAt;
        sampledAt = now;
    }

    void input(int nextX, int nextY, long now) {
        if (dx == nextX && dy == nextY) { return; }
        advance(now);
        inputChangedAt = now;
        if (nextX == 0 && nextY == 0) {
            releaseDx = dx;
            releaseDy = dy;
        }
        dx = nextX;
        dy = nextY;
    }

    void confirm(GameSnapshot.Player player, long now) {
        advance(now);
        serverX = player.x();
        serverY = player.y();
        receivedAt = now;
    }

    void advance(long now) {
        if (now <= sampledAt) { return; }
        long tick = MvpGameRules.TICK_NANOS;
        long deadline = receivedAt + LEAD_TICKS * tick;
        boolean moving = dx != 0 || dy != 0;
        long end = moving ? Math.min(now, deadline) : now;
        double ticks = Math.max(0, end - sampledAt) / (double) tick;
        sampledAt = now;
        if (ticks == 0) { return; }
        double length = Math.max(1, Math.hypot(dx, dy));
        double vx = (int) (dx * MvpGameRules.MOVE_SPEED / length);
        double vy = (int) (dy * MvpGameRules.MOVE_SPEED / length);
        double age = Math.clamp((double) (end - Math.max(receivedAt, inputChangedAt)) / tick, 0, LEAD_TICKS);
        double nextX = x + vx * ticks, nextY = y + vy * ticks;
        // 지연된 서버 위치는 한 프레임에 덮어쓰지 않고 몇 틱에 걸쳐 따라간다.
        double correction = 1 - Math.exp(-ticks / 1.5);
        nextX += (serverX + vx * age - nextX) * correction;
        nextY += (serverY + vy * age - nextY) * correction;
        // 키를 놓은 직후에는 아직 도착하지 않은 이동 결과 때문에 뒤로 미끄러지지 않게 한다.
        if (!moving && now - inputChangedAt < 2 * tick) {
            if ((nextX - x) * releaseDx < 0) { nextX = x; }
            if ((nextY - y) * releaseDy < 0) { nextY = y; }
        }
        double maxLead = Math.max(LEAD_TICKS * MvpGameRules.MOVE_SPEED, Math.hypot(x - serverX, y - serverY));
        double distance = Math.hypot(nextX - serverX, nextY - serverY);
        if (distance > maxLead) {
            nextX = serverX + (nextX - serverX) * maxLead / distance;
            nextY = serverY + (nextY - serverY) * maxLead / distance;
        }
        int size = MvpGameRules.PLAYER_SIZE;
        nextX = Math.clamp(nextX, 0, room.width() - size);
        nextY = Math.clamp(nextY, 0, room.height() - size);
        if (!template.blocksMovement(nextX, y, size)) { x = nextX; }
        if (!template.blocksMovement(x, nextY, size)) { y = nextY; }
    }

    int x() { return (int) Math.round(x); }
    int y() { return (int) Math.round(y); }
}
