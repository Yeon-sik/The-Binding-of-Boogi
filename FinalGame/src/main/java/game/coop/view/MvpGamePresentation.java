import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** 표시 좌표만 보간한다. 전투 판정이나 입력 좌표에는 사용하지 않는다. EDT에서만 호출한다. */
final class MvpGamePresentation {
    private final Map<String, Motion> tracks = new HashMap<>();
    private final Map<String, MvpBulletFlight> flights = new HashMap<>();
    private GameSnapshot latest;
    private long receivedAt;
    private String localId;
    private MvpLocalMotion local;

    // 스냅샷과 개체 이동 및 발사체 예측을 초기화한다.
    void reset() { tracks.clear(); flights.clear(); latest = null; local = null; localId = null; }

    // 로컬 이동 입력을 받아 내 캐릭터의 좌표 예측을 시작하거나 갱신한다.
    void movement(String id, int dx, int dy, MvpRoomTemplate template, long now) {
        if (local == null) {
            if (latest == null || dx == 0 && dy == 0) { return; }
            var player = latest.players().stream().filter(p -> p.playerId().equals(id)).findFirst().orElse(null);
            if (player == null || player.hp() == 0) { return; }
            Motion visual = tracks.get(id);
            localId = id;
            local = new MvpLocalMotion(visual.x(now), visual.y(now), player, MvpRoomGrid.sizeOf(latest), template, receivedAt, now);
        }
        local.input(dx, dy, now);
    }

    // 장애물이 없는 방을 기준으로 스냅샷을 반영한다.
    void accept(GameSnapshot next, long now) {
        accept(next, now, MvpRoomTemplate.OPEN);
    }

    // 새 스냅샷으로 개체의 보간 목표와 발사체 예상 경로를 갱신한다.
    void accept(GameSnapshot next, long now, MvpRoomTemplate template) {
        long ticks = latest == null ? 1 : Math.clamp(next.tick() - latest.tick(), 1, 2);
        long duration = ticks * MvpGameRules.TICK_NANOS;
        Set<String> ids = java.util.stream.Stream.concat(next.players().stream().map(GameSnapshot.Player::playerId),
                next.monsters().stream().map(GameSnapshot.Monster::entityId)).collect(Collectors.toSet());
        tracks.keySet().retainAll(ids);
        if (local != null && !ids.contains(localId)) { local = null; }
        for (var p : next.players()) {
            if (local != null && p.playerId().equals(localId)) {
                Motion previous = tracks.get(localId);
                if (p.hp() == 0 || next.phase() != GameSnapshot.Phase.RUNNING || previous.farFrom(p.x(), p.y())) { local = null; }
                else { local.confirm(p, now); }
            }
            target(p.playerId(), p.x(), p.y(), now, duration);
        }
        for (var m : next.monsters()) { target(m.entityId(), m.x(), m.y(), now, duration); }
        flights.keySet().retainAll(next.bullets().stream().map(GameSnapshot.Bullet::entityId).collect(Collectors.toSet()));
        var room = MvpRoomGrid.sizeOf(next);
        for (var b : next.bullets()) {
            var flight = flights.get(b.entityId());
            if (flight == null) {
                GameSnapshot.Player shooter = !b.hostile() && latest != null && next.tick() - latest.tick() == 1
                        ? next.players().stream().filter(p -> p.playerId().equals(b.ownerId())).findFirst().orElse(null) : null;
                flights.put(b.entityId(), new MvpBulletFlight(b, shooter, next.tick(), now, template, room));
            } else { flight.confirm(b, next.tick(), now, template, room); }
        }
        latest = next;
        receivedAt = now;
    }

    // 보간과 예측 위치를 적용한 현재 화면 프레임을 만든다.
    GameSnapshot frame(long now) {
        if (latest == null) { return null; }
        if (local != null) { local.advance(now); }
        return new GameSnapshot(latest.tick(), latest.phase(), latest.stageId(),
                latest.players().stream().map(p -> new GameSnapshot.Player(p.playerId(),
                        x(p.playerId(), now), y(p.playerId(), now), p.hp(), p.maxHp(), p.gold(), p.potions(), p.items(), p.shield())).toList(),
                latest.monsters().stream().map(m -> new GameSnapshot.Monster(m.entityId(), m.kindId(),
                        x(m.entityId(), now), y(m.entityId(), now), m.hp(), m.maxHp(), m.attack())).toList(),
                latest.bullets().stream().map(b -> flights.get(b.entityId()).frame(b, now)).toList(), latest.pickups(), latest.dungeon(), latest.itemOffers());
    }

    // 내 캐릭터의 예측이나 개체 보간에서 가로 좌표를 구한다.
    private int x(String id, long now) { return local != null && id.equals(localId) ? local.x() : tracks.get(id).x(now); }
    // 내 캐릭터의 예측이나 개체 보간에서 세로 좌표를 구한다.
    private int y(String id, long now) { return local != null && id.equals(localId) ? local.y() : tracks.get(id).y(now); }

    // 이전 화면 위치와 새 스냅샷 위치 사이의 이동을 준비한다.
    private void target(String id, int x, int y, long now, long duration) {
        Motion previous = tracks.get(id);
        if (previous == null || previous.farFrom(x, y)) {
            tracks.put(id, new Motion(x, y, x, y, now, duration));
        } else if (previous.toX != x || previous.toY != y) {
            tracks.put(id, new Motion(previous.x(now), previous.y(now), x, y, now, duration));
        }
    }

    private record Motion(double fromX, double fromY, double toX, double toY, long start, long duration) {
        // 새 위치가 기존 이동 목표에서 멀리 떨어져 있는지 확인한다.
        private boolean farFrom(int x, int y) { return Math.hypot(toX - x, toY - y) > 96; }
        // 보간 시작 이후의 진행률을 0부터 1 사이로 계산한다.
        private double progress(long now) { return Math.clamp((double) (now - start) / duration, 0, 1); }
        // 현재 보간 진행률에 맞는 가로 좌표를 구한다.
        private int x(long now) { return (int) Math.round(fromX + (toX - fromX) * progress(now)); }
        // 현재 보간 진행률에 맞는 세로 좌표를 구한다.
        private int y(long now) { return (int) Math.round(fromY + (toY - fromY) * progress(now)); }
    }
}
