import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 확정 스냅샷 사이의 변화로 전투·획득 효과만 만든다. 피해나 탄도는 바꾸지 않는다. */
final class MvpPaperEffects {
    static final int MAX_EFFECTS = 128;
    static final int FRAME_COUNT = 8;
    private static final double EPSILON = 0.0001;

    enum Kind {
        RELEASE("release", 20, 32), HIT("hit", 25, 48), WALL("wall", 35, 40), LAND("land", 50, 32),
        ENEMY_DEATH("enemy-death-burst", 30, 112, 64, 1400),
        HEAL("heal", 65, 80), GOLD_PICKUP("gold-pickup", 40, 48),
        ITEM_PICKUP("item-pickup", 65, 88), SHIELD_BREAK("shield-break", 40, 96),
        NYANG_RELEASE("nyang-release", 20, 32), NYANG_IMPACT("nyang-impact", 35, 48),
        ERROR_RELEASE("error-release", 20, 56), ERROR_IMPACT("error-impact", 30, 72),
        NOTE_RELEASE("note-release", 20, 44), NOTE_IMPACT("note-impact", 35, 56),
        PLAYER_HIT("hit", 25, 56);

        final String asset;
        final long frameNanos;
        final int size;
        final int frameSize;
        final long lingerNanos;

        Kind(String asset, int frameMillis, int size) {
            this(asset, frameMillis, size, 32, 0);
        }

        Kind(String asset, int frameMillis, int size, int frameSize, int lingerMillis) {
            this.asset = asset;
            frameNanos = frameMillis * 1_000_000L;
            this.size = size;
            this.frameSize = frameSize;
            lingerNanos = lingerMillis * 1_000_000L;
        }

        long duration() { return frameNanos * FRAME_COUNT + lingerNanos; }

        boolean followsPlayer() {
            return this == HEAL || this == GOLD_PICKUP || this == ITEM_PICKUP || this == SHIELD_BREAK || this == PLAYER_HIT;
        }

        boolean enemyRelease() { return this == NYANG_RELEASE || this == ERROR_RELEASE || this == NOTE_RELEASE; }

        boolean enemyProjectile() {
            return enemyRelease() || this == NYANG_IMPACT || this == ERROR_IMPACT || this == NOTE_IMPACT;
        }

        boolean directional() { return this == RELEASE || this == WALL || enemyProjectile(); }

        int playerOffsetY() {
            return switch (this) {
                case HEAL -> -12;
                case GOLD_PICKUP -> -92;
                default -> -40;
            };
        }

        boolean behindActors(long age) {
            return this == LAND || this == RELEASE || this == PLAYER_HIT || enemyRelease()
                    || this == ENEMY_DEATH && age >= frameNanos * 6;
        }
    }

    /** playerId가 있으면 x/y는 해당 캐릭터 발밑에서의 상대 좌표다. */
    record Mark(Kind kind, double x, double y, double angle, long startedAt, String playerId) {
        Mark(Kind kind, double x, double y, double angle, long startedAt) {
            this(kind, x, y, angle, startedAt, null);
        }

        int frame(long now) {
            long age = now - startedAt;
            return age < 0 || age >= kind.duration() ? -1 : Math.min(FRAME_COUNT - 1, (int) (age / kind.frameNanos));
        }
    }

    private record Contact(GameSnapshot.Monster monster, double time) { }
    private record HostileFlight(Flight flight, Kind release, Kind impact, double radius) { }
    private record Ray(double x, double y, double dx, double dy) {
        double x(double time) { return x + dx * time; }
        double y(double time) { return y + dy * time; }
        double angle() { return Math.atan2(dy, dx); }

        double contact(double cx, double cy, double radius) {
            double a = dx * dx + dy * dy;
            double ox = x - cx, oy = y - cy;
            double c = ox * ox + oy * oy - radius * radius;
            if (c <= 0) { return 0; }
            if (a <= EPSILON) { return Double.POSITIVE_INFINITY; }
            double b = 2 * (ox * dx + oy * dy), discriminant = b * b - 4 * a * c;
            if (discriminant < 0) { return Double.POSITIVE_INFINITY; }
            double time = (-b - Math.sqrt(discriminant)) / (2 * a);
            return time >= 0 && time <= 1 ? time : Double.POSITIVE_INFINITY;
        }
    }

    private static final class Flight {
        private GameSnapshot.Bullet last;
        private long tick;
        private double vx, vy;
        private double sourceX, sourceY;

        Flight(GameSnapshot.Bullet bullet, long atTick, GameSnapshot.Player owner) {
            last = bullet;
            tick = atTick;
            if (owner == null) { return; }
            sourceX = owner.x() + MvpGameRules.PLAYER_SIZE / 2.0;
            sourceY = owner.y() + MvpGameRules.PLAYER_SIZE / 2.0;
            double speed = MvpItemCatalog.stats(owner.items()).shotSpeed();
            if (owner.items().contains(MvpItemCatalog.Item.NAMELESS_TEAMMATE.id)) {
                double companionX = Math.max(8, sourceX - 30);
                double fromPlayer = Math.abs(Math.hypot(bullet.x() - sourceX, bullet.y() - sourceY) - speed);
                double fromCompanion = Math.abs(Math.hypot(bullet.x() - companionX, bullet.y() - sourceY) - speed);
                if (fromCompanion < fromPlayer) { sourceX = companionX; }
            }
            double dx = bullet.x() - sourceX;
            double dy = bullet.y() - sourceY;
            // 두 발의 나란한 발사점은 조준 방향으로 오인하지 않는다.
            if (Math.abs(dy) <= 8 && Math.abs(dx) > 8) { dy = 0; }
            else if (Math.abs(dx) <= 8 && Math.abs(dy) > 8) { dx = 0; }
            double length = Math.hypot(dx, dy);
            if (length > 0) {
                vx = dx / length * speed;
                vy = dy / length * speed;
            }
        }

        void observe(GameSnapshot.Bullet next, long atTick) {
            long elapsed = atTick - tick;
            if (elapsed > 0) {
                vx = (double) (next.x() - last.x()) / elapsed;
                vy = (double) (next.y() - last.y()) / elapsed;
            }
            last = next;
            tick = atTick;
        }

        Ray remaining(long atTick) {
            long elapsed = Math.clamp(atTick - tick, 1, 6);
            return new Ray(last.x(), last.y(), vx * elapsed, vy * elapsed);
        }
    }

    private final Map<String, Flight> flights = new HashMap<>();
    private final Map<String, HostileFlight> hostileFlights = new HashMap<>();
    private final List<Mark> marks = new ArrayList<>();
    private GameSnapshot previous;

    void reset() { flights.clear(); hostileFlights.clear(); marks.clear(); previous = null; }

    List<Mark> active(long now) {
        marks.removeIf(mark -> now - mark.startedAt() >= mark.kind().duration());
        return List.copyOf(marks);
    }

    void accept(GameSnapshot next, MvpRoomTemplate template, long now) {
        active(now);
        if (previous != null && (next.tick() < previous.tick() || next.equals(previous))) { return; }
        if (previous != null && (!sameRoom(previous, next) || next.tick() - previous.tick() > 6 || revived(previous, next))) {
            reset();
        }
        if (next.phase() == GameSnapshot.Phase.ABORTED) { reset(); previous = next; return; }
        if (next.phase() != GameSnapshot.Phase.RUNNING) {
            if (previous != null && previous.phase() == GameSnapshot.Phase.RUNNING) {
                observePlayers(next, now);
                observeMonsters(next, new HashSet<>(), now);
            }
            flights.clear(); hostileFlights.clear();
            previous = next;
            return;
        }
        Map<String, GameSnapshot.Bullet> nextShots = new HashMap<>();
        for (var bullet : next.bullets()) { if (!bullet.hostile()) { nextShots.put(bullet.entityId(), bullet); } }
        Set<String> hitMonsters = new HashSet<>();
        if (previous != null && previous.phase() == GameSnapshot.Phase.RUNNING) {
            observePlayers(next, now);
            for (var entry : flights.entrySet()) {
                if (!nextShots.containsKey(entry.getKey())) {
                    Ray ray = entry.getValue().remaining(next.tick());
                    double wall = wallContact(ray, template, MvpRoomGrid.sizeOf(next));
                    Contact contact = firstMonster(ray, Math.min(1, wall), previous, next);
                    if (contact != null) {
                        addHit(contact.monster(), ray.x(contact.time()), ray.y(contact.time()), hitMonsters, now);
                    } else if (Double.isFinite(wall)) {
                        add(Kind.WALL, ray.x(wall), ray.y(wall), ray.angle(), now);
                    } else { add(Kind.LAND, ray.x(1), ray.y(1), 0, now); }
                }
            }
            observeMonsters(next, hitMonsters, now);
        }
        flights.keySet().retainAll(nextShots.keySet());
        for (var bullet : next.bullets()) {
            if (bullet.hostile()) { continue; }
            var flight = flights.get(bullet.entityId());
            if (flight == null) {
                var owner = next.players().stream().filter(p -> p.playerId().equals(bullet.ownerId())).findFirst().orElse(null);
                flight = new Flight(bullet, next.tick(), owner);
                flights.put(bullet.entityId(), flight);
                if (previous != null && previous.phase() == GameSnapshot.Phase.RUNNING && owner != null) {
                    double length = Math.hypot(flight.vx, flight.vy);
                    if (length > 0) {
                        add(Kind.RELEASE, flight.sourceX + flight.vx / length * 26,
                                flight.sourceY + flight.vy / length * 26, Math.atan2(flight.vy, flight.vx), now);
                    }
                }
            } else { flight.observe(bullet, next.tick()); }
        }
        observeHostile(next, template, now);
        previous = next;
    }

    private void observeHostile(GameSnapshot next, MvpRoomTemplate template, long now) {
        Map<String, GameSnapshot.Bullet> shots = new HashMap<>();
        for (var bullet : next.bullets()) { if (bullet.hostile()) { shots.put(bullet.entityId(), bullet); } }
        if (previous != null && previous.phase() == GameSnapshot.Phase.RUNNING && !next.monsters().isEmpty()) {
            for (var entry : hostileFlights.entrySet()) {
                if (shots.containsKey(entry.getKey())) { continue; }
                var tracked = entry.getValue();
                var flight = tracked.flight();
                var owner = next.monsters().stream().filter(monster -> monster.entityId().equals(flight.last.ownerId())).findFirst().orElse(null);
                // 클로드 변신과 방 정리 때 일괄 제거한 탄을 충돌로 표시하지 않는다.
                if (owner != null && owner.kindId().equals(MvpClaudeBossAttack.KIND_ID)) {
                    var pose = MvpClaudeBossAttack.timeline(owner.attack());
                    if (pose != null && pose.pattern() == MvpClaudeBossAttack.Pattern.TRANSFORM) { continue; }
                }
                Ray ray = flight.remaining(next.tick());
                double wall = wallContact(ray, template, MvpRoomGrid.sizeOf(next));
                double contact = playerContact(ray, tracked.radius(), wall, previous, next);
                double end = Double.isFinite(contact) ? contact : Double.isFinite(wall) ? wall : 1;
                double angle = Math.hypot(ray.dx(), ray.dy()) > EPSILON ? ray.angle() : facingAngle(flight.last.facing());
                add(tracked.impact(), ray.x(end), ray.y(end), angle, now);
            }
        }
        hostileFlights.keySet().retainAll(shots.keySet());
        for (var bullet : shots.values()) {
            var tracked = hostileFlights.get(bullet.entityId());
            if (tracked != null) { tracked.flight().observe(bullet, next.tick()); continue; }
            var owner = next.monsters().stream().filter(monster -> monster.entityId().equals(bullet.ownerId())).findFirst().orElse(null);
            if (owner == null) { continue; }
            tracked = hostileFlight(bullet, next.tick(), owner.kindId());
            if (tracked == null) { continue; }
            hostileFlights.put(bullet.entityId(), tracked);
            if (previous != null && previous.phase() == GameSnapshot.Phase.RUNNING) {
                add(tracked.release(), bullet.x(), bullet.y(), facingAngle(bullet.facing()), now);
            }
        }
    }

    private static HostileFlight hostileFlight(GameSnapshot.Bullet bullet, long tick, String kind) {
        Flight flight = new Flight(bullet, tick, null);
        return switch (kind) {
            case MvpNyangAttack.KIND_ID -> new HostileFlight(flight, Kind.NYANG_RELEASE, Kind.NYANG_IMPACT, MvpNyangAttack.SHOT_RADIUS);
            case MvpVscodeBossAttack.KIND_ID -> new HostileFlight(flight, Kind.ERROR_RELEASE, Kind.ERROR_IMPACT, MvpVscodeBossAttack.SHOT_RADIUS);
            case MvpClaudeBossAttack.KIND_ID -> new HostileFlight(flight, Kind.NOTE_RELEASE, Kind.NOTE_IMPACT, MvpClaudeBossAttack.PAPER_RADIUS);
            default -> null;
        };
    }

    private static double facingAngle(GameSnapshot.Facing facing) {
        return switch (facing) {
            case RIGHT -> 0;
            case DOWN -> Math.PI / 2;
            case LEFT -> Math.PI;
            case UP -> -Math.PI / 2;
        };
    }

    private static double playerContact(Ray ray, double radius, double wall, GameSnapshot before, GameSnapshot after) {
        double first = Double.POSITIVE_INFINITY;
        for (var player : before.players()) {
            if (player.hp() == 0) { continue; }
            var next = after.players().stream().filter(p -> p.playerId().equals(player.playerId())).findFirst().orElse(player);
            double offset = MvpGameRules.PLAYER_SIZE / 2.0;
            double contact = Math.min(ray.contact(player.x() + offset, player.y() + offset, offset + radius),
                    ray.contact(next.x() + offset, next.y() + offset, offset + radius));
            if (Double.isFinite(contact) && contact < wall - EPSILON) { first = Math.min(first, contact); }
        }
        return first;
    }

    private void observePlayers(GameSnapshot next, long now) {
        for (var player : next.players()) {
            var old = previous.players().stream().filter(p -> p.playerId().equals(player.playerId())).findFirst().orElse(null);
            if (old == null || old.hp() == 0) { continue; }
            if (player.hp() < Math.min(old.hp(), player.maxHp())) { addPlayer(Kind.PLAYER_HIT, player.playerId(), now); }
            // 쓰러진 캐릭터의 목록 정리를 획득으로 해석하지 않는다.
            if (player.hp() == 0 || next.phase() != GameSnapshot.Phase.RUNNING) { continue; }
            if (player.hp() > old.hp()) { addPlayer(Kind.HEAL, player.playerId(), now); }
            if (player.gold() > old.gold()) { addPlayer(Kind.GOLD_PICKUP, player.playerId(), now); }
            boolean newItem = player.items().stream().anyMatch(id -> !old.items().contains(id));
            boolean newPotion = old.potions() >= 0 && player.potions() > old.potions();
            if (newItem || newPotion) { addPlayer(Kind.ITEM_PICKUP, player.playerId(), now); }
            if (player.shield() < old.shield()) { addPlayer(Kind.SHIELD_BREAK, player.playerId(), now); }
        }
    }

    // 관통탄, 즉시 명중과 같은 틱의 후속 종료 상태도 HP·개체 변화로 표시한다.
    private void observeMonsters(GameSnapshot next, Set<String> hitMonsters, long now) {
        for (var monster : previous.monsters()) {
            var after = next.monsters().stream().filter(m -> m.entityId().equals(monster.entityId())).findFirst().orElse(null);
            if (monster.hp() > 0 && (after == null || after.hp() < monster.hp())) {
                addHit(monster, after == null ? monster.x() : after.x(), after == null ? monster.y() : after.y(), hitMonsters, now);
            }
            if (monster.hp() > 0 && (after == null || after.hp() == 0) && normalEnemy(monster.kindId())) {
                add(Kind.ENEMY_DEATH, after == null ? monster.x() : after.x(),
                        (after == null ? monster.y() : after.y()) - 14, 0, now);
            }
        }
    }

    private void addPlayer(Kind kind, String playerId, long now) {
        if (marks.size() == MAX_EFFECTS) { marks.removeFirst(); }
        marks.add(new Mark(kind, 0, kind.playerOffsetY(), 0, now, playerId));
    }

    private static boolean sameRoom(GameSnapshot before, GameSnapshot after) {
        return before.stageId() == after.stageId()
                && Objects.equals(before.dungeon() == null ? null : before.dungeon().current(),
                        after.dungeon() == null ? null : after.dungeon().current());
    }

    private static boolean revived(GameSnapshot before, GameSnapshot after) {
        return before.players().stream().anyMatch(old -> old.items().contains(MvpItemCatalog.Item.UNDO_KEY.id)
                && after.players().stream().anyMatch(p -> p.playerId().equals(old.playerId())
                        && !p.items().contains(MvpItemCatalog.Item.UNDO_KEY.id)));
    }

    private static boolean normalEnemy(String kind) {
        return kind.equals(MvpNyangAttack.KIND_ID) || kind.equals(MvpGameRules.CHICKEN)
                || kind.equals(MvpSangchiMovement.KIND_ID);
    }

    private static Contact firstMonster(Ray ray, double limit, GameSnapshot before, GameSnapshot after) {
        Contact result = null;
        for (var monster : before.monsters()) {
            if (monster.hp() == 0) { continue; }
            var moved = after.monsters().stream().filter(m -> m.entityId().equals(monster.entityId())).findFirst().orElse(monster);
            double radius = MvpGameRules.monsterHitRadius(monster.kindId());
            double time = Math.min(ray.contact(monster.x(), monster.y(), radius), ray.contact(moved.x(), moved.y(), radius));
            if (time < limit - EPSILON || time == 0 && limit > 0) {
                limit = time;
                result = new Contact(monster, time);
            }
        }
        return result;
    }

    private static double wallContact(Ray ray, MvpRoomTemplate template, MvpRoomGrid.Size room) {
        double time = template.shotContact(ray.x(), ray.y(), ray.dx(), ray.dy());
        if (ray.dx() < 0) { time = Math.min(time, -ray.x() / ray.dx()); }
        else if (ray.dx() > 0) { time = Math.min(time, (room.width() - ray.x()) / ray.dx()); }
        if (ray.dy() < 0) { time = Math.min(time, -ray.y() / ray.dy()); }
        else if (ray.dy() > 0) { time = Math.min(time, (room.height() - ray.y()) / ray.dy()); }
        return time >= -EPSILON && time <= 1 + EPSILON ? Math.clamp(time, 0, 1) : Double.POSITIVE_INFINITY;
    }

    private void addHit(GameSnapshot.Monster monster, double x, double y, Set<String> hitMonsters, long now) {
        if (hitMonsters.add(monster.entityId())) { add(Kind.HIT, x, y, 0, now); }
    }

    private void add(Kind kind, double x, double y, double angle, long now) {
        if ((kind == Kind.RELEASE || kind.enemyRelease()) && marks.stream().anyMatch(mark -> mark.kind() == kind && mark.startedAt() == now
                && Math.hypot(mark.x() - x, mark.y() - y) < 4 && Math.abs(mark.angle() - angle) < 0.1)) { return; }
        if (marks.size() == MAX_EFFECTS) { marks.removeFirst(); }
        marks.add(new Mark(kind, x, y, angle, now));
    }
}
