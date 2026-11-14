import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** B의 서버 전투 모듈. 경기마다 별도 State를 사용하며 소켓·원장·화면을 참조하지 않는다. */
public final class MvpGameModule implements GameModule<MvpGameModule.State> {
    public static final MatchPlan PLAN = new MatchPlan("mvp-gold-1", List.of("stage-1", "stage-2"));
    public static final MatchPlan DUNGEON_PLAN = new MatchPlan("mvp-fixed-rooms-gold-1", List.of("stage-1", "stage-2"));
    private final boolean fixedRooms;

    public MvpGameModule() { this(false); }

    private MvpGameModule(boolean fixedRooms) { this.fixedRooms = fixedRooms; }

    /** 네트워크 계약을 바꾸지 않고 B 로컬에서 먼저 검사하는 고정 지도 모드. */
    public static MvpGameModule fixedRooms() { return new MvpGameModule(true); }

    /** A는 이 상태를 보관해 다음 호출에 전달하기만 하며, 공개 정보는 snapshot으로 얻는다. */
    public static final class State {
        private final List<MvpGameRules.Stage> stages;
        private final Map<String, Fighter> fighters = new LinkedHashMap<>();
        private final Map<String, Monster> monsters = new LinkedHashMap<>();
        private final List<Bullet> bullets = new ArrayList<>();
        private final boolean fixedRooms;
        private final Set<String> visitedRooms = new LinkedHashSet<>();
        private final Set<String> clearedRooms = new LinkedHashSet<>();
        private String dungeonRoomId;
        private long roomVisit;
        private long tick;
        private GameSnapshot.Phase phase = GameSnapshot.Phase.RUNNING;
        private int stageId = 1;
        private long nextStageTick;
        private long monsterCounter;
        private long bulletCounter;
        private boolean goldCollected;

        private State(MatchSetup setup, List<MvpGameRules.Stage> stages, boolean fixedRooms) {
            this.stages = stages;
            this.fixedRooms = fixedRooms;
            tick = setup.startTick();
            for (String id : setup.playerIds()) { fighters.put(id, new Fighter(id)); }
        }
    }

    private static final class Fighter {
        private final String id;
        private final Movement movement = new Movement();
        private int x;
        private int y;
        private int hp = MvpGameRules.PLAYER_HP;
        private long nextShotTick;
        private long nextHurtTick;
        private GameInput.Attack pendingShot;
        private GameInput.Move lastMove;

        private Fighter(String id) { this.id = id; }
    }

    /** v5 MovementInput의 짧은 입력 보존·6틱 만료 규칙을 B 상태 안으로 옮긴다. */
    private static final class Movement {
        private GameInput.Move held;
        private GameInput.Move pending;
        private long expires;

        private void update(GameInput.Move direction, long tick) {
            if (direction.dx() == 0 && direction.dy() == 0) {
                held = null;
            } else {
                if (!direction.equals(held)) { pending = direction; }
                held = direction;
                expires = tick + MvpGameRules.INPUT_TTL;
            }
        }

        private GameInput.Move next(long tick) {
            if (tick >= expires) { clear(); }
            GameInput.Move direction = held != null ? held : pending;
            pending = null;
            return direction;
        }

        private void clear() { held = null; pending = null; }
    }

    private static final class Monster {
        private final String id;
        private final double speed;
        private double x;
        private double y;
        private int hp = MvpGameRules.MONSTER_HP;

        private Monster(String id, MvpGameRules.Stage stage) {
            this.id = id;
            speed = stage.monsterSpeed();
            x = stage.monsterX();
            y = stage.monsterY();
        }
    }

    private static final class Bullet {
        private final String id;
        private final String owner;
        private final double dx;
        private final double dy;
        private double x;
        private double y;

        private Bullet(String id, Fighter fighter, GameInput.Attack attack) {
            this.id = id;
            owner = fighter.id;
            x = fighter.x + MvpGameRules.PLAYER_SIZE / 2.0;
            y = fighter.y + MvpGameRules.PLAYER_SIZE / 2.0;
            dx = attack.dx() * MvpGameRules.BULLET_SPEED;
            dy = attack.dy() * MvpGameRules.BULLET_SPEED;
        }
    }

    @Override
    public StepResult<State> start(MatchSetup setup) {
        Objects.requireNonNull(setup);
        if (!(fixedRooms ? DUNGEON_PLAN : PLAN).rulesVersion().equals(setup.rulesVersion())) {
            throw new IllegalArgumentException("Unsupported MVP rules: " + setup.rulesVersion());
        }
        List<MvpGameRules.Stage> stages = setup.stageDefinitionIds().stream().map(MvpGameRules::stage).toList();
        State state = new State(setup, stages, fixedRooms);
        List<GameDomainEvent> events = new ArrayList<>();
        events.add(new GameDomainEvent.MatchStarted(setup.playerIds(), stages.size()));
        beginStage(state, events);
        return StepResult.accepted(state, events);
    }

    @Override
    public StepResult<State> handle(State state, ActorContext actor, GameInput input) {
        Objects.requireNonNull(input);
        Fighter fighter = state.fighters.get(actor.playerId());
        if (fighter == null) { return StepResult.rejected(state, GameError.NOT_MEMBER); }
        if (state.phase != GameSnapshot.Phase.RUNNING) {
            return StepResult.rejected(state, GameError.NOT_PLAYING);
        }
        if (fighter.hp == 0) { return StepResult.rejected(state, GameError.PLAYER_DOWN); }
        switch (input) {
            case GameInput.Move move -> fighter.movement.update(move, state.tick);
            case GameInput.Attack attack -> {
                long attackTick = state.tick + 1;
                long pending = state.fighters.values().stream().filter(f -> f.pendingShot != null).count();
                if (attackTick < fighter.nextShotTick || state.bullets.size() + pending >= MvpGameRules.MAX_BULLETS) {
                    return StepResult.rejected(state, GameError.COOLDOWN);
                }
                fighter.pendingShot = attack;
                fighter.nextShotTick = attackTick + MvpGameRules.SHOT_COOLDOWN;
            }
        }
        return StepResult.accepted(state, List.of());
    }

    @Override
    public StepResult<State> advance(State state, long nextTick) {
        if (nextTick != state.tick + 1) {
            throw new IllegalArgumentException("Advance exactly one tick at a time");
        }
        state.tick = nextTick;
        List<GameDomainEvent> events = new ArrayList<>();
        List<RewardGrant> rewards = new ArrayList<>();
        if (state.phase == GameSnapshot.Phase.TRANSITION) {
            if (nextTick >= state.nextStageTick) {
                state.stageId++;
                beginStage(state, events);
            }
        } else if (state.phase == GameSnapshot.Phase.RUNNING) {
            movePlayers(state);
            collectGold(state, rewards);
            firePendingShots(state);
            updateBullets(state, events);
            updateMonsters(state, events);
            if (state.fighters.values().stream().noneMatch(fighter -> fighter.hp > 0)) {
                state.phase = GameSnapshot.Phase.FAILED;
                clearControls(state);
                events.add(new GameDomainEvent.MatchFailed(state.stageId, "TEAM_DOWN"));
            } else if (state.fixedRooms) {
                if (state.monsters.isEmpty()) {
                    state.clearedRooms.add(state.dungeonRoomId);
                    if (MvpDungeonMap.room(state.dungeonRoomId).kind() == MvpDungeonMap.Kind.BOSS) {
                        clearStage(state, events);
                    } else { tryDoor(state, events); }
                }
            } else if (state.monsters.isEmpty()) {
                clearStage(state, events);
            }
        }
        return StepResult.accepted(state, events, rewards);
    }

    @Override
    public StepResult<State> abort(State state, AbortReason reason) {
        Objects.requireNonNull(reason);
        if (state.phase.terminal()) { return StepResult.accepted(state, List.of()); }
        state.phase = GameSnapshot.Phase.ABORTED;
        clearControls(state);
        return StepResult.accepted(state, List.of(new GameDomainEvent.MatchAborted(state.stageId, reason)));
    }

    @Override
    public GameSnapshot snapshot(State state) {
        List<GameSnapshot.Player> players = state.fighters.values().stream().map(f ->
                new GameSnapshot.Player(f.id, f.x, f.y, f.hp, MvpGameRules.PLAYER_HP)).toList();
        List<GameSnapshot.Monster> monsters = state.monsters.values().stream().map(m ->
                new GameSnapshot.Monster(m.id, "chaser", (int) Math.round(m.x), (int) Math.round(m.y),
                        m.hp, MvpGameRules.MONSTER_HP)).toList();
        List<GameSnapshot.Bullet> bullets = state.bullets.stream().map(b ->
                new GameSnapshot.Bullet(b.id, b.owner, (int) Math.round(b.x), (int) Math.round(b.y))).toList();
        List<GameSnapshot.Pickup> pickups = goldVisible(state)
                ? List.of(new GameSnapshot.Pickup("G" + state.stageId, MvpGameRules.GOLD_X,
                        MvpGameRules.GOLD_Y, MvpGameRules.TEST_GOLD)) : List.of();
        return new GameSnapshot(state.tick, state.phase, state.stageId, players, monsters, bullets, pickups);
    }

    public MvpDungeonView dungeonSnapshot(State state) {
        if (!state.fixedRooms) { throw new IllegalStateException("Not a fixed-room match"); }
        List<MvpDungeonView.Room> rooms = MvpDungeonMap.ROOMS.stream().map(room -> new MvpDungeonView.Room(
                room.id(), room.label(), room.kind(), room.mapX(), room.mapY(),
                state.visitedRooms.contains(room.id()), state.clearedRooms.contains(room.id()))).toList();
        List<MvpDungeonView.Door> doors = new ArrayList<>();
        MvpDungeonMap.Room current = MvpDungeonMap.room(state.dungeonRoomId);
        for (MvpDungeonMap.Direction direction : MvpDungeonMap.Direction.values()) {
            String target = current.exits().get(direction);
            if (target != null) {
                doors.add(new MvpDungeonView.Door(direction, target,
                        state.phase == GameSnapshot.Phase.RUNNING && state.clearedRooms.contains(current.id())));
            }
        }
        return new MvpDungeonView(state.tick, state.stageId, state.dungeonRoomId, state.roomVisit, rooms, doors);
    }

    private static void beginStage(State state, List<GameDomainEvent> events) {
        state.phase = GameSnapshot.Phase.RUNNING;
        state.nextStageTick = 0;
        state.goldCollected = false;
        clearControls(state);
        int slot = 0;
        for (Fighter fighter : state.fighters.values()) {
            fighter.x = 80 + (slot % 4) * 60;
            fighter.y = Math.min(MvpGameRules.HEIGHT - MvpGameRules.PLAYER_SIZE, 100 + (slot / 4) * 60);
            fighter.nextShotTick = state.tick;
            fighter.nextHurtTick = state.tick + MvpGameRules.HURT_COOLDOWN;
            slot++;
        }
        MvpGameRules.Stage stage = state.stages.get(state.stageId - 1);
        events.add(new GameDomainEvent.StageStarted(state.stageId, stage.id()));
        if (state.fixedRooms) {
            state.visitedRooms.clear(); state.clearedRooms.clear();
            state.dungeonRoomId = MvpDungeonMap.FIRST_ROOM;
            state.visitedRooms.add(state.dungeonRoomId);
            state.roomVisit++;
        }
        spawnMonster(state, stage, events);
    }

    private static void spawnMonster(State state, MvpGameRules.Stage stage, List<GameDomainEvent> events) {
        // 보스방도 지금은 동일한 일반 추적 몬스터를 쓴다.
        Monster monster = new Monster("M" + ++state.monsterCounter, stage);
        state.monsters.put(monster.id, monster);
        events.add(new GameDomainEvent.MonsterSpawned(state.stageId, monster.id, "chaser",
                stage.monsterX(), stage.monsterY(), MvpGameRules.MONSTER_HP));
    }

    private static boolean goldVisible(State state) {
        return state.phase == GameSnapshot.Phase.RUNNING && !state.goldCollected
                && (!state.fixedRooms || MvpDungeonMap.FIRST_ROOM.equals(state.dungeonRoomId));
    }

    private static void collectGold(State state, List<RewardGrant> rewards) {
        if (!goldVisible(state)) { return; }
        // 고정 참가자 순서로 하나만 판정한다. 클라이언트는 수령자나 지급량을 지정하지 않는다.
        for (Fighter fighter : state.fighters.values()) {
            if (fighter.hp == 0) { continue; }
            int closestX = Math.clamp(MvpGameRules.GOLD_X, fighter.x, fighter.x + MvpGameRules.PLAYER_SIZE);
            int closestY = Math.clamp(MvpGameRules.GOLD_Y, fighter.y, fighter.y + MvpGameRules.PLAYER_SIZE);
            if (Math.hypot(closestX - MvpGameRules.GOLD_X, closestY - MvpGameRules.GOLD_Y)
                    <= MvpGameRules.GOLD_RADIUS) {
                state.goldCollected = true;
                rewards.add(new RewardGrant("stage-" + state.stageId + "-gold", fighter.id,
                        MvpGameRules.TEST_GOLD, Map.of()));
                return;
            }
        }
    }

    private static void clearStage(State state, List<GameDomainEvent> events) {
        events.add(new GameDomainEvent.StageCleared(state.stageId));
        clearControls(state);
        if (state.stageId == state.stages.size()) {
            state.phase = GameSnapshot.Phase.CLEARED;
            events.add(new GameDomainEvent.MatchCleared(state.stageId));
        } else {
            state.phase = GameSnapshot.Phase.TRANSITION;
            state.nextStageTick = state.tick + MvpGameRules.TRANSITION_TICKS;
        }
    }

    private static void tryDoor(State state, List<GameDomainEvent> events) {
        MvpDungeonMap.Room current = MvpDungeonMap.room(state.dungeonRoomId);
        // 서버가 고정한 참가자 순서로 한 건만 선택한다. 도착한 두 입력이 경기를 두 번 이동시키지 않는다.
        for (Fighter fighter : state.fighters.values()) {
            if (fighter.hp == 0 || fighter.lastMove == null) { continue; }
            for (MvpDungeonMap.Direction direction : MvpDungeonMap.Direction.values()) {
                String target = current.exits().get(direction);
                if (target != null && atDoor(fighter, direction)) {
                    enterDungeonRoom(state, target, direction, events);
                    return;
                }
            }
        }
    }

    private static boolean atDoor(Fighter fighter, MvpDungeonMap.Direction direction) {
        boolean horizontal = direction.dx != 0;
        if (horizontal) {
            return fighter.lastMove.dx() == direction.dx
                    && Math.abs(centerY(fighter) - MvpGameRules.HEIGHT / 2.0) <= MvpDungeonMap.DOOR_HALF_WIDTH
                    && (direction.dx < 0 ? fighter.x == 0 : fighter.x == MvpGameRules.WIDTH - MvpGameRules.PLAYER_SIZE);
        }
        return fighter.lastMove.dy() == direction.dy
                && Math.abs(centerX(fighter) - MvpGameRules.WIDTH / 2.0) <= MvpDungeonMap.DOOR_HALF_WIDTH
                && (direction.dy < 0 ? fighter.y == 0 : fighter.y == MvpGameRules.HEIGHT - MvpGameRules.PLAYER_SIZE);
    }

    private static void enterDungeonRoom(State state, String target, MvpDungeonMap.Direction direction,
            List<GameDomainEvent> events) {
        clearControls(state);
        state.dungeonRoomId = target;
        state.roomVisit++;
        state.visitedRooms.add(target);
        int slot = 0;
        for (Fighter fighter : state.fighters.values()) {
            int offset = (slot++ % 2 == 0 ? -24 : 24);
            if (direction.dx != 0) {
                fighter.x = direction.dx > 0 ? 48 : MvpGameRules.WIDTH - MvpGameRules.PLAYER_SIZE - 48;
                fighter.y = MvpGameRules.HEIGHT / 2 - MvpGameRules.PLAYER_SIZE / 2 + offset;
            } else {
                fighter.x = MvpGameRules.WIDTH / 2 - MvpGameRules.PLAYER_SIZE / 2 + offset;
                fighter.y = direction.dy > 0 ? 48 : MvpGameRules.HEIGHT - MvpGameRules.PLAYER_SIZE - 48;
            }
        }
        if (!state.clearedRooms.contains(target)) {
            MvpGameRules.Stage stage = state.stages.get(state.stageId - 1);
            spawnMonster(state, new MvpGameRules.Stage(stage.id(), 480, 210, stage.monsterSpeed()), events);
        }
    }

    private static void movePlayers(State state) {
        for (Fighter fighter : state.fighters.values()) {
            GameInput.Move move = fighter.movement.next(state.tick);
            fighter.lastMove = move;
            if (fighter.hp == 0 || move == null) { continue; }
            double length = Math.hypot(move.dx(), move.dy());
            int dx = (int) (move.dx() * MvpGameRules.MOVE_SPEED / length);
            int dy = (int) (move.dy() * MvpGameRules.MOVE_SPEED / length);
            fighter.x = Math.clamp(fighter.x + dx, 0, MvpGameRules.WIDTH - MvpGameRules.PLAYER_SIZE);
            fighter.y = Math.clamp(fighter.y + dy, 0, MvpGameRules.HEIGHT - MvpGameRules.PLAYER_SIZE);
        }
    }

    private static void firePendingShots(State state) {
        for (Fighter fighter : state.fighters.values()) {
            if (fighter.pendingShot == null) { continue; }
            state.bullets.add(new Bullet("B" + ++state.bulletCounter, fighter, fighter.pendingShot));
            fighter.pendingShot = null;
        }
    }

    private static void updateBullets(State state, List<GameDomainEvent> events) {
        var iterator = state.bullets.iterator();
        while (iterator.hasNext()) {
            Bullet bullet = iterator.next();
            double endX = bullet.x + bullet.dx;
            double endY = bullet.y + bullet.dy;
            Monster hit = null;
            double first = Double.POSITIVE_INFINITY;
            for (Monster monster : state.monsters.values()) {
                double time = collisionTime(bullet.x, bullet.y, endX, endY,
                        monster.x, monster.y, MvpGameRules.HIT_RADIUS);
                if (time >= 0 && time < first) { first = time; hit = monster; }
            }
            if (hit != null) {
                hit.hp = Math.max(0, hit.hp - MvpGameRules.SHOT_DAMAGE);
                iterator.remove();
                if (hit.hp == 0) {
                    state.monsters.remove(hit.id);
                    events.add(new GameDomainEvent.MonsterKilled(state.stageId, hit.id, bullet.owner));
                }
            } else if (endX < 0 || endX > MvpGameRules.WIDTH || endY < 0 || endY > MvpGameRules.HEIGHT) {
                iterator.remove();
            } else {
                bullet.x = endX;
                bullet.y = endY;
            }
        }
    }

    /** v5 GameWorld의 선분 충돌을 복사해 고속 총알이 적을 건너뛰지 않도록 한다. */
    private static double collisionTime(double x, double y, double endX, double endY,
            double cx, double cy, double radius) {
        double dx = endX - x;
        double dy = endY - y;
        double ox = x - cx;
        double oy = y - cy;
        double c = ox * ox + oy * oy - radius * radius;
        if (c <= 0) { return 0; }
        double a = dx * dx + dy * dy;
        if (a == 0) { return -1; }
        double b = 2 * (ox * dx + oy * dy);
        double discriminant = b * b - 4 * a * c;
        if (discriminant < 0) { return -1; }
        double time = (-b - Math.sqrt(discriminant)) / (2 * a);
        return time >= 0 && time <= 1 ? time : -1;
    }

    private static void updateMonsters(State state, List<GameDomainEvent> events) {
        for (Monster monster : state.monsters.values()) {
            Fighter nearest = null;
            double distance = Double.POSITIVE_INFINITY;
            for (Fighter fighter : state.fighters.values()) {
                if (fighter.hp == 0) { continue; }
                double candidate = Math.hypot(centerX(fighter) - monster.x, centerY(fighter) - monster.y);
                if (candidate < distance) { nearest = fighter; distance = candidate; }
            }
            if (nearest == null) { continue; }
            if (distance > 0) {
                double step = Math.min(distance, monster.speed);
                monster.x += (centerX(nearest) - monster.x) / distance * step;
                monster.y += (centerY(nearest) - monster.y) / distance * step;
            }
            if (Math.hypot(centerX(nearest) - monster.x, centerY(nearest) - monster.y)
                    <= MvpGameRules.CONTACT_RADIUS && state.tick >= nearest.nextHurtTick) {
                nearest.hp = Math.max(0, nearest.hp - MvpGameRules.CONTACT_DAMAGE);
                nearest.nextHurtTick = state.tick + MvpGameRules.HURT_COOLDOWN;
                if (nearest.hp == 0) {
                    nearest.movement.clear();
                    events.add(new GameDomainEvent.PlayerDown(state.stageId, nearest.id, "CONTACT"));
                }
            }
        }
    }

    private static double centerX(Fighter fighter) { return fighter.x + MvpGameRules.PLAYER_SIZE / 2.0; }
    private static double centerY(Fighter fighter) { return fighter.y + MvpGameRules.PLAYER_SIZE / 2.0; }

    private static void clearControls(State state) {
        state.bullets.clear();
        for (Fighter fighter : state.fighters.values()) {
            fighter.movement.clear();
            fighter.pendingShot = null;
            fighter.lastMove = null;
        }
    }
}
