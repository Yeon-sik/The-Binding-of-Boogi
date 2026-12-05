import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** EDT-owned visual positions. Never used for collision, scoring, input coordinates or ledger checks. */
public final class WorldPresentation {
    private static final long TICK = GameProtocol.TICK_INTERVAL_MS * 1_000_000L;
    private static final long PREDICTION_LIMIT = 100_000_000L;
    private static final long STALE_AFTER = 150_000_000L;
    private final Map<String, Motion> players = new HashMap<>();
    private final Map<String, Motion> monsters = new HashMap<>();
    private final Map<String, Motion> bullets = new HashMap<>();
    private WorldSnapshot latest;
    private int dx;
    private int dy;

    // 화면의 이전 스냅샷과 이동 보간 상태를 비운다.
    public void reset() {
        latest = null;
        players.clear(); monsters.clear(); bullets.clear();
        dx = 0; dy = 0;
    }

    // 로컬 이동 방향을 축마다 -1, 0, 1로 바꾼다.
    public void direction(int x, int y) {
        dx = Integer.signum(x); dy = Integer.signum(y);
    }

    // 서버 스냅샷을 받아 각 개체의 화면 이동 목표를 갱신한다.
    public void accept(WorldSnapshot next, String localId, long now) {
        boolean discontinuity = latest == null || !latest.epoch().equals(next.epoch())
                || !latest.phase().equals(next.phase());
        long duration = latest == null ? TICK : Math.clamp(next.tick() - latest.tick(), 1, 2) * TICK;
        if (discontinuity) { reset(); }
        latest = next;
        retain(players, next.players().stream().map(WorldSnapshot.Player::id).collect(Collectors.toSet()));
        retain(monsters, next.monsters().stream().map(WorldSnapshot.Monster::id).collect(Collectors.toSet()));
        retain(bullets, next.bullets().stream().map(WorldSnapshot.Bullet::id).collect(Collectors.toSet()));
        for (var p : next.players()) {
            boolean controllable = p.hp() > 0 && (next.phase().equals("LOBBY")
                    || next.phase().equals("RUNNING") && p.active());
            target(players, p.id(), p.x(), p.y(), now, duration, p.id().equals(localId), !controllable);
        }
        for (var m : next.monsters()) { target(monsters, m.id(), m.x(), m.y(), now, duration, false, false); }
        for (var b : next.bullets()) { target(bullets, b.id(), b.x(), b.y(), now, duration, false, false); }
    }

    // 월드 스냅샷 사이에 온 플레이어 위치를 반영한다.
    public void position(PlayerState state, String localId, long now) {
        // STATE can arrive between WORLD snapshots (including from the previous server version).
        if (latest == null || !players.containsKey(state.playerId())) { return; }
        target(players, state.playerId(), state.x(), state.y(), now, TICK,
                state.playerId().equals(localId), false);
    }

    // 보간과 로컬 이동 예측을 적용해 그릴 프레임을 만든다.
    public WorldSnapshot frame(String localId, long now) {
        if (latest == null) { return null; }
        var renderedPlayers = latest.players().stream().map(p -> {
            Motion m = players.get(p.id());
            boolean predict = p.id().equals(localId) && p.hp() > 0
                    && (latest.phase().equals("LOBBY") || latest.phase().equals("RUNNING") && p.active());
            if (predict) { m.predict(now, dx, dy); } else { m.interpolate(now); }
            return new WorldSnapshot.Player(p.id(), coordinate(m.x, GameProtocol.WIDTH - GameProtocol.PLAYER_SIZE),
                    coordinate(m.y, GameProtocol.HEIGHT - GameProtocol.PLAYER_SIZE), p.hp(), p.ready(), p.active(),
                    p.kills(), p.pickups(), p.score());
        }).toList();
        var renderedMonsters = latest.monsters().stream().map(m -> {
            Motion pos = monsters.get(m.id()); pos.interpolate(now);
            return new WorldSnapshot.Monster(m.id(), coordinate(pos.x, GameProtocol.WIDTH),
                    coordinate(pos.y, GameProtocol.HEIGHT), m.hp());
        }).toList();
        var renderedBullets = latest.bullets().stream().map(b -> {
            Motion pos = bullets.get(b.id()); pos.interpolate(now);
            return new WorldSnapshot.Bullet(b.id(), coordinate(pos.x, GameProtocol.WIDTH),
                    coordinate(pos.y, GameProtocol.HEIGHT), b.owner());
        }).toList();
        return new WorldSnapshot(latest.epoch(), latest.tick(), latest.phase(), latest.wave(), latest.remaining(),
                latest.sequence(), latest.hash(), renderedPlayers, renderedMonsters, renderedBullets, latest.items());
    }

    // 그리기 좌표를 정수로 바꾸고 전장 범위에 맞춘다.
    private static int coordinate(double value, int max) { return Math.clamp(Math.round(value), 0, max); }
    // 서버 스냅샷에 남아 있는 개체의 이동 상태만 보관한다.
    private static void retain(Map<String, Motion> tracks, Set<String> ids) { tracks.keySet().retainAll(ids); }

    // 이동 거리에 따라 화면 위치를 즉시 맞추거나 보간 목표를 바꾼다.
    private static void target(Map<String, Motion> tracks, String id, int x, int y, long now,
            long duration, boolean local, boolean snap) {
        Motion m = tracks.get(id);
        if (m == null || snap || Math.hypot(m.tx - x, m.ty - y) > 96) {
            tracks.put(id, new Motion(x, y, now));
            return;
        }
        m.received = now;
        if (m.tx == x && m.ty == y) { return; } // WORLD must not restart an identical STATE interpolation.
        if (!local) { m.interpolate(now); }
        m.fromX = m.x; m.fromY = m.y;
        m.tx = x; m.ty = y; m.start = now; m.duration = duration;
    }

    private static final class Motion {
        double x, y, fromX, fromY, tx, ty;
        long start, received, sampled, duration = TICK;

        // 보간에 쓸 시작 위치와 목표 위치를 초기화한다.
        Motion(double x, double y, long now) {
            this.x = fromX = tx = x; this.y = fromY = ty = y;
            start = received = sampled = now;
        }

        // 지나간 시간에 맞춰 시작점과 목표점 사이의 좌표를 계산한다.
        void interpolate(long now) {
            double t = Math.clamp((double) (now - start) / duration, 0, 1);
            x = fromX + (tx - fromX) * t; y = fromY + (ty - fromY) * t;
            sampled = now;
        }

        // 이동 키 입력으로 내 캐릭터의 화면 좌표를 예측한다.
        void predict(long now, int dx, int dy) {
            double dt = Math.clamp((now - sampled) / 1_000_000_000.0, 0, 0.05);
            sampled = now;
            long age = Math.max(0, now - received);
            if (age > STALE_AFTER) { dx = 0; dy = 0; }
            double length = Math.max(1, Math.hypot(dx, dy));
            double speed = GameProtocol.MAX_MOVE_PER_TICK * 1000.0 / GameProtocol.TICK_INTERVAL_MS;
            double vx = dx / length * speed, vy = dy / length * speed;
            double lead = Math.min(age, PREDICTION_LIMIT) / 1_000_000_000.0;
            x += vx * dt; y += vy * dt;
            double correction = 1 - Math.exp(-dt / 0.08);
            x += (tx + vx * lead - x) * correction;
            y += (ty + vy * lead - y) * correction;
            // A stalled link cannot make the visible player run indefinitely ahead of the server.
            double distance = Math.hypot(x - tx, y - ty);
            double maxLead = speed * PREDICTION_LIMIT / 1_000_000_000.0;
            if (distance > maxLead) {
                x = tx + (x - tx) * maxLead / distance;
                y = ty + (y - ty) * maxLead / distance;
            }
        }
    }
}
