package networkgame.client.view;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import networkgame.game.api.GameSnapshot;

// 같은 개체의 이전 화면 좌표에서 서버가 보낸 새 좌표까지의 이동을 기억하는 보간기다.
/** 표시 좌표만 보간한다. 전투 판정이나 입력 좌표에는 사용하지 않는다. EDT에서만 호출한다. */
final class MvpGamePresentation {
    private static final long TICK_NANOS = 50_000_000L;
    private final Map<String, Motion> tracks = new HashMap<>();
    private GameSnapshot latest;

    void reset() { tracks.clear(); latest = null; }

    // 보간 지속 시간을 구하고 사라진 개체를 정리한 뒤 개체별 새 목표 좌표를 등록한다.
    void accept(GameSnapshot next, long now) {
        long duration = latest == null ? TICK_NANOS : Math.clamp(next.tick() - latest.tick(), 1, 2) * TICK_NANOS;
        Set<String> ids = java.util.stream.Stream.concat(next.players().stream().map(GameSnapshot.Player::playerId),
                java.util.stream.Stream.concat(next.monsters().stream().map(GameSnapshot.Monster::entityId),
                        next.bullets().stream().map(GameSnapshot.Bullet::entityId))).collect(Collectors.toSet());
        tracks.keySet().retainAll(ids);
        for (var p : next.players()) { target(p.playerId(), p.x(), p.y(), now, duration); }
        for (var m : next.monsters()) { target(m.entityId(), m.x(), m.y(), now, duration); }
        for (var b : next.bullets()) { target(b.entityId(), b.x(), b.y(), now, duration); }
        latest = next;
    }

    // 현재 시각에 계산한 좌표를 넣은 화면용 스냅샷을 만든다.
    GameSnapshot frame(long now) {
        if (latest == null) { return null; }
        return new GameSnapshot(latest.tick(), latest.phase(), latest.stageId(),
                latest.players().stream().map(p -> new GameSnapshot.Player(p.playerId(),
                        x(p.playerId(), now), y(p.playerId(), now), p.hp(), p.maxHp())).toList(),
                latest.monsters().stream().map(m -> new GameSnapshot.Monster(m.entityId(), m.kindId(),
                        x(m.entityId(), now), y(m.entityId(), now), m.hp(), m.maxHp(), m.attack())).toList(),
                latest.bullets().stream().map(b -> new GameSnapshot.Bullet(b.entityId(), b.ownerId(),
                        x(b.entityId(), now), y(b.entityId(), now), b.facing())).toList(), latest.pickups(), latest.dungeon());
    }

    private int x(String id, long now) { return tracks.get(id).x(now); }
    private int y(String id, long now) { return tracks.get(id).y(now); }

    private void target(String id, int x, int y, long now, long duration) {
        Motion previous = tracks.get(id);
        if (previous == null || Math.hypot(previous.toX - x, previous.toY - y) > 96) {
            tracks.put(id, new Motion(x, y, x, y, now, duration));
        } else {
            tracks.put(id, new Motion(previous.x(now), previous.y(now), x, y, now, duration));
        }
    }

    private record Motion(double fromX, double fromY, double toX, double toY, long start, long duration) {
        private double progress(long now) { return Math.clamp((double) (now - start) / duration, 0, 1); }
        private int x(long now) { return (int) Math.round(fromX + (toX - fromX) * progress(now)); }
        private int y(long now) { return (int) Math.round(fromY + (toY - fromY) * progress(now)); }
    }
}
