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

    void reset() { tracks.clear(); flights.clear(); latest = null; local = null; localId = null; }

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

    void accept(GameSnapshot next, long now) {
        accept(next, now, MvpRoomTemplate.OPEN);
    }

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

    private int x(String id, long now) { return local != null && id.equals(localId) ? local.x() : tracks.get(id).x(now); }
    private int y(String id, long now) { return local != null && id.equals(localId) ? local.y() : tracks.get(id).y(now); }

    private void target(String id, int x, int y, long now, long duration) {
        Motion previous = tracks.get(id);
        if (previous == null || previous.farFrom(x, y)) {
            tracks.put(id, new Motion(x, y, x, y, now, duration));
        } else if (previous.toX != x || previous.toY != y) {
            tracks.put(id, new Motion(previous.x(now), previous.y(now), x, y, now, duration));
        }
    }

    private record Motion(double fromX, double fromY, double toX, double toY, long start, long duration) {
        private boolean farFrom(int x, int y) { return Math.hypot(toX - x, toY - y) > 96; }
        private double progress(long now) { return Math.clamp((double) (now - start) / duration, 0, 1); }
        private int x(long now) { return (int) Math.round(fromX + (toX - fromX) * progress(now)); }
        private int y(long now) { return (int) Math.round(fromY + (toY - fromY) * progress(now)); }
    }
}
