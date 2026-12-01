/** 직선 탄도의 표시 시계. 도착 간격과 무관하게 서버 틱당 이동량을 사용한다. */
final class MvpBulletFlight {
    private static final int MAX_LEAD_TICKS = 4;
    private final long firstTick;
    private final int firstX, firstY;
    private long lastTick, anchorTime;
    private double anchorTick, speed = 1, vx, vy, limit;

    MvpBulletFlight(GameSnapshot.Bullet shot, GameSnapshot.Player shooter, long tick, long now,
            MvpRoomTemplate template, MvpRoomGrid.Size room) {
        firstTick = lastTick = tick;
        firstX = shot.x();
        firstY = shot.y();
        anchorTick = tick;
        anchorTime = now;
        if (shooter != null) {
            int dx = firstX - shooter.x() - MvpGameRules.PLAYER_SIZE / 2;
            int dy = firstY - shooter.y() - MvpGameRules.PLAYER_SIZE / 2;
            if ((dx == 0 || dy == 0) && Math.abs(dx) + Math.abs(dy) == MvpGameRules.BULLET_SPEED) {
                vx = dx;
                vy = dy;
            }
        }
        updateLimit(shot, template, room);
    }

    void confirm(GameSnapshot.Bullet shot, long tick, long now, MvpRoomTemplate template, MvpRoomGrid.Size room) {
        if (tick <= lastTick) { return; }
        double shown = displayTick(now);
        vx = (double) (shot.x() - firstX) / (tick - firstTick);
        vy = (double) (shot.y() - firstY) / (tick - firstTick);
        anchorTick = shown;
        anchorTime = now;
        lastTick = tick;
        double lag = tick - shown;
        speed = Math.abs(lag) <= 1 ? 1 : Math.clamp(1 + lag * 0.1, 0.8, 1.35);
        updateLimit(shot, template, room);
    }

    private void updateLimit(GameSnapshot.Bullet shot, MvpRoomTemplate template, MvpRoomGrid.Size room) {
        if (vx == 0 && vy == 0) { limit = lastTick; return; }
        double dx = vx * MAX_LEAD_TICKS, dy = vy * MAX_LEAD_TICKS;
        double fraction = Math.min(1, template.shotContact(shot.x(), shot.y(), dx, dy));
        if (dx != 0) { fraction = Math.min(fraction, ((dx < 0 ? 0 : room.width()) - shot.x()) / dx); }
        if (dy != 0) { fraction = Math.min(fraction, ((dy < 0 ? 0 : room.height()) - shot.y()) / dy); }
        limit = lastTick + MAX_LEAD_TICKS * Math.max(0, fraction);
    }

    private double displayTick(long now) {
        return Math.min(limit, anchorTick + Math.max(0, now - anchorTime) * speed / MvpGameRules.TICK_NANOS);
    }

    GameSnapshot.Bullet frame(GameSnapshot.Bullet shot, long now) {
        double elapsed = displayTick(now) - firstTick;
        return new GameSnapshot.Bullet(shot.entityId(), shot.ownerId(),
                (int) Math.round(firstX + elapsed * vx), (int) Math.round(firstY + elapsed * vy), shot.facing());
    }
}
