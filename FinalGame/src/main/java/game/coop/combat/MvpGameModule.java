import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Collections;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/** B의 서버 전투 모듈. 경기마다 별도 State를 사용하며 소켓·원장·화면을 참조하지 않는다. */
public final class MvpGameModule implements GameModule<MvpGameModule.State> {
    public static final MatchPlan PLAN = new MatchPlan("mvp-gold-2", List.of("stage-1", "stage-2"));
    public static final MatchPlan DUNGEON_PLAN = new MatchPlan("mvp-fixed-rooms-gold-2", List.of("stage-1", "stage-2"));
    public static final MatchPlan RANDOM_PLAN = new MatchPlan("mvp-random-rooms-gold-3", List.of("stage-1", "stage-2"));
    public static final MatchPlan ITEM_PLAN = new MatchPlan("mvp-random-rooms-items-1", List.of("stage-1", "stage-2"));

    static final int HEAL_PRICE = 10;
    static final int SHOP_HEAL = 3;

    private enum Mode {
        LINEAR(PLAN), FIXED(DUNGEON_PLAN), RANDOM(RANDOM_PLAN), ITEMS(ITEM_PLAN), ITEM_PRACTICE(ITEM_PLAN),
        BOSS_PRACTICE(RANDOM_PLAN), CLAUDE_PRACTICE(RANDOM_PLAN), ROOM_PRACTICE(RANDOM_PLAN);

        private final MatchPlan plan;
        // 게임 모드에 적용할 경기 계획을 보관한다.
        Mode(MatchPlan plan) { this.plan = plan; }
    }

    private final Mode mode;
    private final MvpRoomTemplate practiceTemplate;

    // 기본 선형 사냥 모드의 게임 모듈을 만든다.
    public MvpGameModule() { this(Mode.LINEAR); }

    // 경기에 적용할 모드를 설정한다.
    private MvpGameModule(Mode mode) { this(mode, null); }

    private MvpGameModule(Mode mode, MvpRoomTemplate practiceTemplate) {
        this.mode = mode;
        this.practiceTemplate = practiceTemplate;
    }

    /** 스테이지마다 같은 고정 지도에서 일반방과 보스방을 진행한다. */
    public static MvpGameModule fixedRooms() { return new MvpGameModule(Mode.FIXED); }

    // 무작위로 연결된 던전 방을 사용하는 모듈을 만든다.
    public static MvpGameModule randomRooms() { return new MvpGameModule(Mode.RANDOM); }
    // 아이템 상점과 황금방을 포함한 던전 모듈을 만든다.
    public static MvpGameModule itemRooms() { return new MvpGameModule(Mode.ITEMS); }
    // 서버 없이 아이템 규칙을 연습할 모듈을 만든다.
    static MvpGameModule itemPractice() { return new MvpGameModule(Mode.ITEM_PRACTICE); }
    // 아이템 상점과 획득 기능을 사용하는 모드인지 확인한다.
    private static boolean itemsMode(Mode mode) { return mode == Mode.ITEMS || mode == Mode.ITEM_PRACTICE; }

    // VS Code 보스를 바로 연습할 모듈을 만든다.
    static MvpGameModule bossPractice() { return new MvpGameModule(Mode.BOSS_PRACTICE); }
    // 클로드 보스를 바로 연습할 모듈을 만든다.
    static MvpGameModule claudePractice() { return new MvpGameModule(Mode.CLAUDE_PRACTICE); }

    // 방 연습도 실제 문 이동과 동일한 모듈을 사용하며 지도에 선택한 방만 고정한다.
    static MvpGameModule roomPractice(MvpRoomTemplate template) {
        MvpRoomTemplate.forCell(new DungeonLayout.Cell("FIGHT_1", DungeonLayout.Kind.NORMAL, 2, 1, 0, template.name()));
        return new MvpGameModule(Mode.ROOM_PRACTICE, template);
    }

    /** A는 이 상태를 보관해 다음 호출에 전달하기만 하며, 공개 정보는 snapshot으로 얻는다. */
    public static final class State {
        private final List<MvpGameRules.Stage> stages;
        private final Map<String, Fighter> fighters = new LinkedHashMap<>();
        private final Map<String, Monster> monsters = new LinkedHashMap<>();
        private final List<Bullet> bullets = new ArrayList<>();
        private final Mode mode;
        private final MvpRoomTemplate practiceTemplate;
        private final MvpRoomGrid.Size roomSize;
        private final long matchSeed;
        private final Map<String, List<GameSnapshot.ItemOffer>> itemOffers = new LinkedHashMap<>();
        private final Set<String> flawless = new HashSet<>();
        private final List<RewardGrant> bossRewards = new ArrayList<>();
        private final Set<String> pendingRevives = new HashSet<>();
        private long itemCounter;
        private List<MvpDungeonMap.Room> rooms = List.of();
        private GameSnapshot.Dungeon dungeon;
        private long tick;
        private GameSnapshot.Phase phase = GameSnapshot.Phase.RUNNING;
        private int stageId = 1;
        private long nextStageTick;
        private long monsterCounter;
        private long bulletCounter;
        private boolean goldCollected;
        private boolean bossStarted;

        // 참가자와 스테이지 설정으로 경기 내부 상태를 만든다.
        private State(MatchSetup setup, List<MvpGameRules.Stage> stages, Mode mode, MvpRoomTemplate practiceTemplate) {
            this.stages = stages;
            this.mode = mode;
            this.practiceTemplate = practiceTemplate;
            boolean tiled = mode == Mode.RANDOM || itemsMode(mode) || mode == Mode.BOSS_PRACTICE || mode == Mode.CLAUDE_PRACTICE || mode == Mode.ROOM_PRACTICE;
            roomSize = tiled ? MvpRoomGrid.DUNGEON : MvpRoomGrid.CLASSIC;
            matchSeed = tiled ? Long.parseUnsignedLong(setup.matchId().substring(16), 16) : 0;
            tick = setup.startTick();
            for (String id : setup.playerIds()) { fighters.put(id, new Fighter(id)); }
        }
    }

    private static final class Fighter {
        private final MvpRunItems items = new MvpRunItems();
        private final String id;
        private final Movement movement = new Movement();
        private int x;
        private int y;
        private MvpWalkVelocity velocity = MvpWalkVelocity.STOP;
        private int hp = MvpGameRules.PLAYER_HP;
        private long gold;
        private int potions;
        private double nextShotTick;
        private long nextCompanionTick;
        private Random criticalRandom;
        private long nextHurtTick;
        private GameInput.Attack pendingShot;
        private GameInput.Move lastMove;
        private GameInput.Move heldAtUnlock;
        /** 재접속 유예 중. 움직이지 않고 피해를 받지 않으며 몬스터의 추적·탄환 대상에서 빠진다. */
        private boolean away;

        // 전투 참가자의 플레이어 ID를 보관한다.
        private Fighter(String id) { this.id = id; }

        // 플레이어가 살아 있고 연결되어 있어 공격할 수 있는지 확인한다.
        private boolean targetable() { return hp > 0 && !away; }

        // 이동 입력과 관성을 함께 초기화한다.
        private void stopMovement() {
            movement.clear();
            lastMove = null;
            heldAtUnlock = null;
            velocity = MvpWalkVelocity.STOP;
        }
    }

    /** v5 MovementInput의 짧은 입력 보존·6틱 만료 규칙을 B 상태 안으로 옮긴다. */
    private static final class Movement {
        private GameInput.Move held;
        private GameInput.Move pending;
        private long expires;

        // 이번 이동 입력을 기억해 다음 틱에서 사용할 수 있게 한다.
        private void update(GameInput.Move direction, long tick) {
            if (direction.dx() == 0 && direction.dy() == 0) {
                held = null;
            } else {
                if (!direction.equals(held)) { pending = direction; }
                held = direction;
                expires = tick + MvpGameRules.INPUT_TTL;
            }
        }

        // 입력 유효 시간을 확인하고 이번 틱의 이동 방향을 꺼낸다.
        private GameInput.Move next(long tick) {
            if (tick >= expires) { clear(); }
            GameInput.Move direction = held != null ? held : pending;
            pending = null;
            return direction;
        }

        // 현재 유지 중이거나 대기 중인 이동 입력을 비운다.
        private void clear() { held = null; pending = null; }
    }

    private static final class Monster {
        private final String id;
        private final String kind;
        private final MvpNyangAttack nyangAttack;
        private final MvpVscodeBossAttack bossAttack;
        private final MvpClaudeBossAttack claudeAttack;
        private final MvpWanderingMovement chickenMovement;
        private final MvpSangchiMovement sangchiMovement;
        private final double speed;
        private double x;
        private double y;
        private final int maxHp;
        private int hp;

        // 몬스터의 위치와 종류별 이동 및 공격 상태를 초기화한다.
        private Monster(String id, String kind, int x, int y, double chaseSpeed, long seed, long tick) {
            this.id = id;
            this.kind = kind;
            nyangAttack = kind.equals(MvpNyangAttack.KIND_ID) ? new MvpNyangAttack() : null;
            bossAttack = kind.equals(MvpVscodeBossAttack.KIND_ID) ? new MvpVscodeBossAttack(tick) : null;
            claudeAttack = kind.equals(MvpClaudeBossAttack.KIND_ID) ? new MvpClaudeBossAttack(tick, seed) : null;
            chickenMovement = kind.equals(MvpGameRules.CHICKEN) ? MvpWanderingMovement.chicken(seed) : null;
            sangchiMovement = kind.equals(MvpSangchiMovement.KIND_ID) ? new MvpSangchiMovement(seed) : null;
            speed = bossAttack != null ? MvpVscodeBossAttack.WALK_SPEED : nyangAttack == null ? chaseSpeed : MvpNyangAttack.WALK_SPEED;
            maxHp = claudeAttack != null ? MvpClaudeBossAttack.MAX_HP : bossAttack == null ? MvpGameRules.MONSTER_HP : MvpVscodeBossAttack.MAX_HP;
            hp = maxHp;
            this.x = x;
            this.y = y;
        }
    }

    private static final class Bullet {
        private final String id;
        private final String owner;
        private double dx;
        private double dy;
        private final GameSnapshot.Facing facing;
        private int damage;
        private final double radius;
        private double x;
        private double y;
        private final Set<String> hitMonsters = new HashSet<>();
        private int maxHits = 1;
        private int remainingHits = 1;
        private double range = Double.POSITIVE_INFINITY;
        private double travelled;
        private boolean boomerang;
        private boolean returning;

        // 소유자와 방향을 기준으로 발사체의 기본 피해와 반경을 설정한다.
        private Bullet(String id, String owner, double x, double y, double dx, double dy, GameSnapshot.Facing facing) {
            this(id, owner, x, y, dx, dy, facing, facing == null ? MvpGameRules.SHOT_DAMAGE : MvpNyangAttack.DAMAGE,
                    facing == null ? 0 : MvpNyangAttack.SHOT_RADIUS);
        }

        // 발사체의 위치, 속도, 피해와 충돌 반경을 설정한다.
        private Bullet(String id, String owner, double x, double y, double dx, double dy,
                GameSnapshot.Facing facing, int damage, double radius) {
            this.id = id;
            this.owner = owner;
            this.x = x;
            this.y = y;
            this.dx = dx;
            this.dy = dy;
            this.facing = facing;
            this.damage = damage;
            this.radius = radius;
        }

        // 몬스터가 쏜 발사체인지 확인한다.
        private boolean hostile() { return facing != null; }
    }

    // 경기 설정을 검증하고 참가자와 첫 스테이지를 시작한다.
    @Override
    public StepResult<State> start(MatchSetup setup) {
        Objects.requireNonNull(setup);
        if (!mode.plan.rulesVersion().equals(setup.rulesVersion())) {
            throw new IllegalArgumentException("Unsupported MVP rules: " + setup.rulesVersion());
        }
        List<MvpGameRules.Stage> stages = setup.stageDefinitionIds().stream().map(MvpGameRules::stage).toList();
        State state = new State(setup, stages, mode, practiceTemplate);
        List<GameDomainEvent> events = new ArrayList<>();
        events.add(new GameDomainEvent.MatchStarted(setup.playerIds(), stages.size()));
        beginStage(state, events);
        return StepResult.accepted(state, events);
    }

    // 참가자의 이동, 공격, 아이템, 상호작용 입력을 검증해 반영한다.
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
            case GameInput.BuyHeal ignored -> {
                if (!canBuyPotion(state, fighter) || fighter.hp == fighter.items.stats().maxHp()) {
                    return StepResult.rejected(state, GameError.SHOP_UNAVAILABLE);
                }
                fighter.gold -= HEAL_PRICE;
                fighter.hp = Math.min(fighter.items.stats().maxHp(), fighter.hp + SHOP_HEAL);
            }
            case GameInput.BuyPotion ignored -> {
                if (!canBuyPotion(state, fighter)) { return StepResult.rejected(state, GameError.SHOP_UNAVAILABLE); }
                fighter.gold -= HEAL_PRICE;
                fighter.potions++;
            }
            case GameInput.UsePotion ignored -> {
                if (fighter.potions == 0 || fighter.hp == fighter.items.stats().maxHp()) {
                    return StepResult.rejected(state, GameError.SHOP_UNAVAILABLE);
                }
                fighter.potions--;
                fighter.hp = Math.min(fighter.items.stats().maxHp(), fighter.hp + SHOP_HEAL);
            }
            case GameInput.Interact ignored -> {
                return interact(state, fighter);
            }
            case GameInput.Move move -> {
                if (!move.equals(fighter.heldAtUnlock)) { fighter.heldAtUnlock = null; }
                fighter.movement.update(move, state.tick);
            }
            case GameInput.Attack attack -> {
                long attackTick = state.tick + 1;
                long pending = state.fighters.values().stream().filter(f -> f.pendingShot != null).count();
                if (attackTick < fighter.nextShotTick || state.bullets.size() + pending >= MvpGameRules.MAX_BULLETS) {
                    return StepResult.rejected(state, GameError.COOLDOWN);
                }
                fighter.pendingShot = attack;
                double interval = MvpGameRules.SHOT_COOLDOWN / fighter.items.stats().attackRate();
                fighter.nextShotTick = (fighter.nextShotTick <= state.tick ? attackTick : fighter.nextShotTick) + interval;
            }
        }
        return StepResult.accepted(state, List.of());
    }

    // 연결이 끊긴 플레이어를 멈추고 복귀 상태를 반영한다.
    @Override
    public StepResult<State> presence(State state, ActorContext actor, boolean away) {
        Fighter fighter = state.fighters.get(actor.playerId());
        if (fighter == null) { return StepResult.rejected(state, GameError.NOT_MEMBER); }
        fighter.away = away;
        if (away) { state.flawless.remove(fighter.id); }
        // 끊기기 직전의 이동·발사 입력이 유예 중에 남아 캐릭터를 움직이지 않게 한다.
        fighter.stopMovement();
        fighter.pendingShot = null;
        return StepResult.accepted(state, List.of());
    }

    // 한 틱 동안 이동, 공격, 충돌, 방과 스테이지 진행을 갱신한다.
    @Override
    public StepResult<State> advance(State state, long nextTick) {
        if (nextTick != state.tick + 1) {
            throw new IllegalArgumentException("Advance exactly one tick at a time");
        }
        state.tick = nextTick;
        List<GameDomainEvent> events = new ArrayList<>();
        if (state.phase == GameSnapshot.Phase.TRANSITION) {
            if (nextTick >= state.nextStageTick) {
                state.stageId++;
                beginStage(state, events);
            }
        } else if (state.phase == GameSnapshot.Phase.RUNNING) {
            MvpRoomTemplate template = state.dungeon == null ? MvpRoomTemplate.OPEN
                    : MvpDungeonMap.room(state.rooms, state.dungeon.current().roomId()).template();
            movePlayers(state, template);
            collectGold(state);
            firePendingShots(state);
            fireCompanions(state);
            updateBullets(state, template, events);
            if (state.pendingRevives.isEmpty()) { updateMonsters(state, template, events); }
            if (!state.pendingRevives.isEmpty()) { resetCombatRoom(state, events); }
            if (state.fighters.values().stream().noneMatch(fighter -> fighter.hp > 0)) {
                finishMatch(state, GameSnapshot.Phase.FAILED);
                events.add(new GameDomainEvent.MatchFailed(state.stageId, "TEAM_DOWN"));
            } else if (state.dungeon != null) {
                if (state.monsters.isEmpty()) {
                    GameSnapshot.RoomVisit current = state.dungeon.current();
                    if (!state.dungeon.clearedRooms().contains(current.roomId())) {
                        clearDungeonRoom(state, events);
                        // 잠긴 문을 밀던 입력으로 전리품을 보기도 전에 둘 다 퇴장하는 것을 막는다.
                        var room = MvpDungeonMap.room(state.rooms, current.roomId());
                        for (var fighter : state.fighters.values()) {
                            if (fighter.lastMove != null && room.exits().keySet().stream()
                                    .anyMatch(direction -> atDoor(fighter, direction, state.roomSize))) {
                                fighter.heldAtUnlock = fighter.lastMove;
                            }
                        }
                    } else {
                        tryDoor(state, events);
                    }
                }
            } else if (state.monsters.isEmpty()) {
                clearStage(state, nextTick, events);
            }
        }
        var result = new StepResult<>(state, events, null, state.bossRewards);
        state.bossRewards.clear();
        return result;
    }

    // 진행 중인 경기를 중단하고 중단 이벤트를 만든다.
    @Override
    public StepResult<State> abort(State state, AbortReason reason) {
        Objects.requireNonNull(reason);
        if (state.phase.terminal()) { return StepResult.accepted(state, List.of()); }
        finishMatch(state, GameSnapshot.Phase.ABORTED);
        return StepResult.accepted(state, List.of(new GameDomainEvent.MatchAborted(state.stageId, reason)));
    }

    // 전투 내부 상태에서 클라이언트에 공개할 스냅샷을 만든다.
    @Override
    public GameSnapshot snapshot(State state) {
        List<GameSnapshot.Player> players = state.fighters.values().stream().map(f ->
                new GameSnapshot.Player(f.id, f.x, f.y, f.hp, f.items.stats().maxHp(), f.gold,
                        state.mode == Mode.RANDOM || itemsMode(state.mode) ? f.potions : GameSnapshot.Player.NO_INVENTORY,
                        f.items.owned(), f.items.shield())).toList();
        List<GameSnapshot.Monster> monsters = state.monsters.values().stream().map(m ->
                new GameSnapshot.Monster(m.id, m.kind, (int) Math.round(m.x), (int) Math.round(m.y), m.hp,
                        m.maxHp, state.phase != GameSnapshot.Phase.RUNNING ? null
                                : m.claudeAttack != null ? m.claudeAttack.pose(state.tick)
                                : m.bossAttack != null ? m.bossAttack.pose(state.tick)
                                : m.nyangAttack == null ? null : m.nyangAttack.pose(state.tick))).toList();
        List<GameSnapshot.Bullet> bullets = state.bullets.stream().map(b ->
                new GameSnapshot.Bullet(b.id, b.owner, (int) Math.round(b.x), (int) Math.round(b.y), b.facing)).toList();
        List<GameSnapshot.Pickup> pickups = goldVisible(state)
                ? List.of(new GameSnapshot.Pickup("G" + state.stageId, MvpGameRules.GOLD_X,
                        MvpGameRules.GOLD_Y, MvpGameRules.TEST_GOLD)) : List.of();
        List<GameSnapshot.ItemOffer> offers = state.dungeon == null ? List.of()
                : state.itemOffers.getOrDefault(state.dungeon.current().roomId(), List.of());
        return new GameSnapshot(state.tick, state.phase, state.stageId, players, monsters, bullets, pickups, state.dungeon, offers);
    }

    // 현재 던전의 방별 배치와 방문 상태를 모은다.
    public MvpDungeonView dungeonSnapshot(State state) {
        if (state.dungeon == null) { throw new IllegalStateException("Not a dungeon match"); }
        return MvpDungeonView.from(snapshot(state));
    }

    // 주변 아이템이나 스테이지 출구에 대한 상호작용을 처리한다.
    private static StepResult<State> interact(State state, Fighter fighter) {
        if (state.dungeon == null) { return StepResult.rejected(state, GameError.ITEM_UNAVAILABLE); }
        String room = state.dungeon.current().roomId();
        if (MvpStageExit.available(state.phase, MvpDungeonMap.room(state.rooms, room).kind(),
                state.dungeon.clearedRooms().contains(room)) && MvpStageExit.inRange(state.roomSize, fighter.x, fighter.y)) {
            var events = new ArrayList<GameDomainEvent>();
            // 입력은 틱을 진행하기 전에 처리한다. 전환 시간은 다음 공개 스냅샷부터 센다.
            clearStage(state, state.tick + 1, events);
            return StepResult.accepted(state, events);
        }
        if (!itemsMode(state.mode) && !state.itemOffers.containsKey(room)) { return StepResult.rejected(state, GameError.ITEM_UNAVAILABLE); }
        var offers = state.itemOffers.getOrDefault(room, List.of());
        var nearest = offers.stream().filter(offer -> offer.availableTo(fighter.id))
                .min(java.util.Comparator.comparingDouble(offer -> Math.hypot(offer.x() - centerX(fighter), offer.y() - centerY(fighter))));
        if (nearest.isEmpty() || Math.hypot(nearest.get().x() - centerX(fighter), nearest.get().y() - centerY(fighter)) > 72) {
            if (canBuyPotion(state, fighter) && Math.hypot(state.roomSize.centerX() - centerX(fighter),
                    state.roomSize.centerY() - centerY(fighter)) <= 72) {
                fighter.gold -= HEAL_PRICE; fighter.potions++;
                return StepResult.accepted(state, List.of());
            }
            return StepResult.rejected(state, GameError.ITEM_UNAVAILABLE);
        }
        var offer = nearest.get();
        var item = MvpItemCatalog.find(offer.itemId());
        if (!fighter.items.canAcquire(item) || fighter.gold < offer.price()
                || item == MvpItemCatalog.Item.STALE_LUNCH && fighter.hp == fighter.items.stats().maxHp() && !offer.drop()) {
            return StepResult.rejected(state, GameError.ITEM_UNAVAILABLE);
        }
        int oldMax = fighter.items.stats().maxHp();
        fighter.items.acquire(item);
        fighter.gold -= offer.price();
        int heal = item == MvpItemCatalog.Item.STALE_LUNCH ? 2 * MvpItemCatalog.HEALTH_CELL
                : item == MvpItemCatalog.Item.LAST_BANDAGE ? MvpItemCatalog.HEALTH_CELL : 0;
        fighter.hp = Math.min(fighter.items.stats().maxHp(), fighter.hp + heal + Math.max(0, fighter.items.stats().maxHp() - oldMax));
        if (item == MvpItemCatalog.Item.NAMELESS_TEAMMATE) { fighter.nextCompanionTick = state.tick + 40; }
        offers.removeIf(candidate -> candidate.entityId().equals(offer.entityId())
                || offer.ownerPlayerId() != null && offer.ownerPlayerId().equals(candidate.ownerPlayerId()));
        return StepResult.accepted(state, List.of(new GameDomainEvent.ItemAcquired(state.stageId, fighter.id,
                offer.entityId(), item.id, offer.price())));
    }

    // 몬스터 종류와 전리품 규칙에 따라 아이템을 떨어뜨린다.
    private static void dropLoot(State state, Monster monster) {
        if (state.mode != Mode.RANDOM && state.mode != Mode.ITEMS) { return; }
        String roomId = state.dungeon.current().roomId();
        var room = MvpDungeonMap.room(state.rooms, roomId);
        boolean boss = room.kind() == DungeonLayout.Kind.BOSS;
        var eligible = MvpItemCatalog.all().stream().filter(item -> state.fighters.values().stream()
                .anyMatch(f -> f.hp > 0 && f.items.canAcquire(item))).toList();
        long seed = state.matchSeed ^ (Long.parseLong(monster.id.substring(1)) * 0x9E3779B97F4A7C15L);
        var item = MvpLoot.roll(seed, boss, eligible);
        if (item == null) { return; }
        var offers = state.itemOffers.computeIfAbsent(roomId, ignored -> new ArrayList<>());
        if (offers.size() >= 12) { return; }
        var tile = MvpLoot.position(room.template(), boss, monster.x, monster.y, offers);
        offers.add(new GameSnapshot.ItemOffer("I" + ++state.itemCounter, item.id, tile.centerX(), tile.centerY(), 0, null));
    }

    // 상점방이나 황금방에 제안할 아이템을 처음 한 번 배치한다.
    private static void prepareItemOffers(State state, MvpDungeonMap.Room room) {
        if (state.itemOffers.containsKey(room.id()) || room.kind() != DungeonLayout.Kind.GOLD && room.kind() != DungeonLayout.Kind.SHOP) { return; }
        var result = new ArrayList<GameSnapshot.ItemOffer>();
        var random = new Random(state.matchSeed ^ ((long) state.stageId << 40) ^ room.id().hashCode());
        if (room.kind() == DungeonLayout.Kind.GOLD) {
            int row = 0;
            for (var fighter : state.fighters.values()) {
                var choices = new ArrayList<>(MvpItemCatalog.all().stream().filter(item -> item != MvpItemCatalog.Item.STALE_LUNCH
                        && fighter.items.canAcquire(item)).toList());
                Collections.shuffle(choices, random);
                var selected = new ArrayList<MvpItemCatalog.Item>();
                choices.stream().filter(MvpItemCatalog.Item::special).findFirst().ifPresent(selected::add);
                for (var item : choices) { if (selected.size() < 3 && !selected.contains(item)) { selected.add(item); } }
                for (int column = 0; column < selected.size(); column++) {
                    result.add(new GameSnapshot.ItemOffer("I" + ++state.itemCounter, selected.get(column).id,
                            state.roomSize.centerX() + (column - 1) * 140, state.roomSize.centerY() + (row == 0 ? -66 : 66), 0, fighter.id));
                }
                row++;
            }
        } else {
            var choices = new ArrayList<>(MvpItemCatalog.all().stream().filter(item -> !item.special()
                    && state.fighters.values().stream().anyMatch(f -> f.items.canAcquire(item))).toList());
            Collections.shuffle(choices, random);
            for (int i = 0; i < Math.min(2, choices.size()); i++) {
                var item = choices.get(i);
                result.add(new GameSnapshot.ItemOffer("I" + ++state.itemCounter, item.id,
                        state.roomSize.centerX() + (i == 0 ? -160 : 160), state.roomSize.centerY(), item.price, null));
            }
        }
        state.itemOffers.put(room.id(), result);
    }

    // 쓰러진 참가자를 복귀시키고 전투방을 초기 상태로 되돌린다.
    private static void resetCombatRoom(State state, List<GameDomainEvent> events) {
        clearControls(state);
        for (String playerId : state.pendingRevives) {
            Fighter fighter = state.fighters.get(playerId);
            fighter.x = 48; fighter.y = state.roomSize.centerY() - MvpGameRules.PLAYER_SIZE / 2;
        }
        state.pendingRevives.clear();
        state.monsters.clear();
        events.add(new GameDomainEvent.DungeonRoomReset(state.stageId, state.dungeon.current()));
        var stage = state.stages.get(state.stageId - 1);
        prepareDungeonRoom(state, stage, stage.monsterX(), stage.monsterY(), events);
    }

    // 스테이지의 번호와 방, 몬스터, 수집품을 초기화한다.
    private static void beginStage(State state, List<GameDomainEvent> events) {
        state.phase = GameSnapshot.Phase.RUNNING;
        state.nextStageTick = 0;
        state.goldCollected = false;
        state.itemOffers.clear();
        state.flawless.clear();
        state.bossStarted = false;
        clearControls(state);
        int slot = 0;
        for (Fighter fighter : state.fighters.values()) {
            fighter.items.beginStage();
            if (fighter.criticalRandom == null) { fighter.criticalRandom = new Random(state.matchSeed ^ fighter.id.hashCode()); }
            fighter.nextCompanionTick = state.tick + 40;
            fighter.x = 80 + (slot % 4) * 60;
            fighter.y = Math.min(state.roomSize.height() - MvpGameRules.PLAYER_SIZE, 100 + (slot / 4) * 60);
            fighter.nextShotTick = state.tick;
            fighter.nextHurtTick = state.tick + MvpGameRules.HURT_COOLDOWN;
            slot++;
        }
        MvpGameRules.Stage stage = state.stages.get(state.stageId - 1);
        DungeonLayout layout = switch (state.mode) {
            case RANDOM, ITEMS -> MvpDungeonMap.generate(state.stageId, state.matchSeed);
            case ITEM_PRACTICE -> MvpDungeonMap.ITEM_PRACTICE_LAYOUT;
            case BOSS_PRACTICE, CLAUDE_PRACTICE -> MvpDungeonMap.BOSS_PRACTICE_LAYOUT;
            case ROOM_PRACTICE -> new DungeonLayout(List.of(
                    new DungeonLayout.Cell("START", DungeonLayout.Kind.START, 1, 1, -1),
                    new DungeonLayout.Cell("FIGHT_1", DungeonLayout.Kind.NORMAL, 2, 1, 0, state.practiceTemplate.name()),
                    new DungeonLayout.Cell("BOSS", DungeonLayout.Kind.BOSS, 2, 2, 1)));
            default -> null;
        };
        events.add(new GameDomainEvent.StageStarted(state.stageId, stage.id(), layout));
        if (state.mode == Mode.LINEAR) {
            spawnMonster(state, MvpGameRules.CHASER, stage.monsterX(), stage.monsterY(), stage.monsterSpeed(), events);
            return;
        }
        state.rooms = MvpDungeonMap.rooms(layout);
        long visitNumber = state.dungeon == null ? 1 : state.dungeon.current().number() + 1;
        var first = new GameSnapshot.RoomVisit(state.rooms.getFirst().id(), visitNumber);
        state.dungeon = GameSnapshot.Dungeon.beginStage(first, state.dungeon, layout);
        events.add(new GameDomainEvent.DungeonRoomDiscovered(state.stageId, first));
        prepareDungeonRoom(state, stage, stage.monsterX(), stage.monsterY(), events);
    }

    // 현재 방에서 주울 수 있는 골드가 표시되는지 확인한다.
    private static boolean goldVisible(State state) {
        return state.phase == GameSnapshot.Phase.RUNNING && !state.goldCollected
                && (state.dungeon == null || state.rooms.getFirst().id().equals(state.dungeon.current().roomId()));
    }

    // 플레이어가 골드에 닿으면 해당 플레이어의 경기 골드에 더한다.
    private static void collectGold(State state) {
        if (!goldVisible(state)) { return; }
        // 동시 접촉은 고정 참가자 순서로 처리하고 한 명에게만 지급한다.
        for (Fighter fighter : state.fighters.values()) {
            if (fighter.hp == 0) { continue; }
            int closestX = Math.clamp(MvpGameRules.GOLD_X, fighter.x, fighter.x + MvpGameRules.PLAYER_SIZE);
            int closestY = Math.clamp(MvpGameRules.GOLD_Y, fighter.y, fighter.y + MvpGameRules.PLAYER_SIZE);
            if (Math.hypot(closestX - MvpGameRules.GOLD_X, closestY - MvpGameRules.GOLD_Y) <= MvpGameRules.GOLD_RADIUS) {
                state.goldCollected = true;
                fighter.gold += MvpGameRules.TEST_GOLD;
                return;
            }
        }
    }

    // 몬스터 ID와 시드를 정해 배치하고 등장 이벤트를 기록한다.
    private static void spawnMonster(State state, String kind, int x, int y, double chaseSpeed, List<GameDomainEvent> events) {
        long number = ++state.monsterCounter;
        long seed = state.matchSeed ^ (0xD1342543DE82EF95L * number);
        Monster monster = new Monster("M" + number, kind, x, y, chaseSpeed, seed, state.tick);
        state.monsters.put(monster.id, monster);
        events.add(new GameDomainEvent.MonsterSpawned(state.stageId, monster.id, monster.kind, x, y, monster.maxHp));
    }

    // 스테이지 완료를 기록하고 다음 층 또는 경기 승리를 결정한다.
    private static void clearStage(State state, long transitionTick, List<GameDomainEvent> events) {
        events.add(new GameDomainEvent.StageCleared(state.stageId));
        if (state.stageId == state.stages.size()) {
            finishMatch(state, GameSnapshot.Phase.CLEARED);
            events.add(new GameDomainEvent.MatchCleared(state.stageId));
        } else {
            state.phase = GameSnapshot.Phase.TRANSITION;
            clearControls(state);
            state.nextStageTick = transitionTick + MvpGameRules.TRANSITION_TICKS;
        }
    }

    // 참가자가 열린 문으로 갈 수 있는지 확인하고 연결된 방으로 이동한다.
    private static void tryDoor(State state, List<GameDomainEvent> events) {
        MvpDungeonMap.Room current = MvpDungeonMap.room(state.rooms, state.dungeon.current().roomId());
        // 서버가 고정한 참가자 순서로 한 건만 선택한다. 도착한 두 입력이 경기를 두 번 이동시키지 않는다.
        for (Fighter fighter : state.fighters.values()) {
            if (fighter.hp == 0 || fighter.lastMove == null || fighter.heldAtUnlock != null) { continue; }
            for (MvpDungeonMap.Direction direction : MvpDungeonMap.Direction.values()) {
                String target = current.exits().get(direction);
                if (target != null && atDoor(fighter, direction, state.roomSize)) {
                    enterDungeonRoom(state, target, direction, events);
                    return;
                }
            }
        }
    }

    // 플레이어가 지정한 방향의 출입구에 닿았는지 확인한다.
    private static boolean atDoor(Fighter fighter, MvpDungeonMap.Direction direction, MvpRoomGrid.Size size) {
        boolean horizontal = direction.dx != 0;
        if (horizontal) {
            return fighter.lastMove.dx() == direction.dx
                    && Math.abs(centerY(fighter) - size.centerY()) <= MvpDungeonMap.DOOR_HALF_WIDTH
                    && (direction.dx < 0 ? fighter.x == 0 : fighter.x == size.width() - MvpGameRules.PLAYER_SIZE);
        }
        return fighter.lastMove.dy() == direction.dy
                && Math.abs(centerX(fighter) - size.centerX()) <= MvpDungeonMap.DOOR_HALF_WIDTH
                && (direction.dy < 0 ? fighter.y == 0 : fighter.y == size.height() - MvpGameRules.PLAYER_SIZE);
    }

    // 이동 입력을 비우고 새 던전 방의 방문과 입장을 처리한다.
    private static void enterDungeonRoom(State state, String target, MvpDungeonMap.Direction direction,
            List<GameDomainEvent> events) {
        clearControls(state);
        var visit = new GameSnapshot.RoomVisit(target, state.dungeon.current().number() + 1);
        boolean firstVisit = !state.dungeon.visitedRooms().contains(target);
        state.dungeon = state.dungeon.enter(visit);
        if (firstVisit) { events.add(new GameDomainEvent.DungeonRoomDiscovered(state.stageId, visit)); }
        MvpRoomGrid.Size size = state.roomSize;
        int inset = MvpDungeonMap.DOOR_ENTRY_INSET;
        int slot = 0;
        for (Fighter fighter : state.fighters.values()) {
            int offset = (slot++ % 2 == 0 ? -24 : 24);
            if (direction.dx != 0) {
                fighter.x = direction.dx > 0 ? inset : size.width() - MvpGameRules.PLAYER_SIZE - inset;
                fighter.y = size.centerY() - MvpGameRules.PLAYER_SIZE / 2 + offset;
            } else {
                fighter.x = size.centerX() - MvpGameRules.PLAYER_SIZE / 2 + offset;
                fighter.y = direction.dy > 0 ? inset : size.height() - MvpGameRules.PLAYER_SIZE - inset;
            }
        }
        MvpGameRules.Stage stage = state.stages.get(state.stageId - 1);
        prepareDungeonRoom(state, stage, 480, 210, events);
    }

    // 현재 방의 템플릿에 맞춰 전투 개체와 보상을 배치한다.
    private static void prepareDungeonRoom(State state, MvpGameRules.Stage stage, int fixedX, int fixedY, List<GameDomainEvent> events) {
        String roomId = state.dungeon.current().roomId();
        if (state.dungeon.clearedRooms().contains(roomId)) { return; }
        MvpDungeonMap.Room room = MvpDungeonMap.room(state.rooms, roomId);
        if (!room.kind().combat()) {
            if (room.kind() == DungeonLayout.Kind.GOLD || itemsMode(state.mode)) { prepareItemOffers(state, room); }
            clearDungeonRoom(state, events);
            return;
        }
        if (room.kind() == DungeonLayout.Kind.BOSS) {
            var spawn = room.template().monsterSpawns().getFirst();
            // 부활로 같은 방을 다시 만들 때는 이미 받은 피해를 지우지 않는다.
            if (!state.bossStarted) {
                state.bossStarted = true;
                state.fighters.values().stream().filter(Fighter::targetable).forEach(f -> state.flawless.add(f.id));
            }
            boolean claude = state.mode == Mode.CLAUDE_PRACTICE || state.stageId == 2;
            spawnMonster(state, claude ? MvpClaudeBossAttack.KIND_ID : MvpVscodeBossAttack.KIND_ID,
                    spawn.centerX(), spawn.centerY(), MvpVscodeBossAttack.WALK_SPEED, events);
            return;
        }
        if (state.mode == Mode.FIXED) {
            spawnMonster(state, MvpGameRules.CHASER, fixedX, fixedY, stage.monsterSpeed(), events);
            return;
        }
        String monsterKind = room.kind() == DungeonLayout.Kind.NORMAL
                ? room.template().monsterKind(MvpDungeonMap.normalMonsterKind(roomId)) : MvpGameRules.CHASER;
        for (MvpRoomGrid.Tile tile : room.template().monsterSpawns()) {
            spawnMonster(state, monsterKind, tile.centerX(), tile.centerY(), stage.monsterSpeed(), events);
        }
    }

    // 현재 방을 정리 상태로 바꾸고 적의 발사체를 제거한다.
    private static void clearDungeonRoom(State state, List<GameDomainEvent> events) {
        state.dungeon = state.dungeon.clearCurrent();
        state.bullets.removeIf(Bullet::hostile);
        events.add(new GameDomainEvent.DungeonRoomCleared(state.stageId, state.dungeon.current()));
        if (itemsMode(state.mode) || state.mode == Mode.RANDOM) {
            var room = MvpDungeonMap.room(state.rooms, state.dungeon.current().roomId());
            if (room.kind().combat()) {
                for (var fighter : state.fighters.values()) {
                    if (fighter.hp == 0) { continue; }
                    if (itemsMode(state.mode)) { fighter.gold += room.kind() == DungeonLayout.Kind.BOSS ? 20 : 5; }
                    if (fighter.hp < fighter.items.stats().maxHp()) {
                        fighter.hp = Math.min(fighter.items.stats().maxHp(), fighter.hp + fighter.items.roomHeal());
                    }
                }
            }
        }
    }

    // 입력과 관성을 적용해 방 내부에서 플레이어를 이동시킨다.
    private static void movePlayers(State state, MvpRoomTemplate template) {
        boolean inertia = state.mode == Mode.RANDOM || itemsMode(state.mode) || state.mode == Mode.BOSS_PRACTICE || state.mode == Mode.CLAUDE_PRACTICE || state.mode == Mode.ROOM_PRACTICE;
        int size = MvpGameRules.PLAYER_SIZE;
        for (Fighter fighter : state.fighters.values()) {
            if (fighter.hp == 0) { continue; }
            GameInput.Move move = fighter.movement.next(state.tick);
            // 문 진입은 남은 속도와 별도로 현재 이동 입력을 확인한다.
            fighter.lastMove = move;
            if (move == null) { fighter.heldAtUnlock = null; }
            fighter.velocity = fighter.velocity.next(move == null ? 0 : move.dx(), move == null ? 0 : move.dy(), inertia,
                    fighter.items.stats().moveSpeed());
            var moved = MvpRoomCollision.slide(template, state.roomSize, fighter.x, fighter.y,
                    (int) fighter.velocity.x(), (int) fighter.velocity.y(), size);
            fighter.x = (int) moved.x();
            fighter.y = (int) moved.y();
            fighter.velocity = fighter.velocity.hitWall(moved.blockedX(), moved.blockedY());
        }
    }

    // 대기 중인 공격 입력을 소비해 플레이어의 발사체를 만든다.
    private static void firePendingShots(State state) {
        for (Fighter fighter : state.fighters.values()) {
            GameInput.Attack attack = fighter.pendingShot;
            if (attack == null) { continue; }
            fighter.pendingShot = null;
            var stats = fighter.items.stats();
            int count = stats.doubleShot() ? 2 : 1;
            if (state.bullets.size() + count > MvpGameRules.MAX_BULLETS) { continue; }
            for (int i = 0; i < count; i++) {
                double offset = count == 1 ? 0 : i == 0 ? -8 : 8;
                int damage = Math.max(1, (int) Math.round(stats.damage() * (count == 2 ? 0.65 : 1)));
                if (stats.critChance() > 0 && fighter.criticalRandom.nextInt(100) < stats.critChance()) { damage *= 2; }
                var bullet = new Bullet("B" + ++state.bulletCounter, fighter.id,
                        centerX(fighter) - attack.dy() * offset, centerY(fighter) + attack.dx() * offset,
                        attack.dx() * stats.shotSpeed(), attack.dy() * stats.shotSpeed(), null, damage, 0);
                if (itemsMode(state.mode) || state.mode == Mode.RANDOM) {
                    bullet.range = stats.range();
                    bullet.maxHits = stats.piercing() ? 2 : 1;
                    bullet.remainingHits = bullet.maxHits;
                    bullet.boomerang = stats.returning();
                }
                state.bullets.add(bullet);
            }
        }
    }

    // 보조 캐릭터의 발사 조건이 맞으면 발사체를 만든다.
    private static void fireCompanions(State state) {
        if (state.monsters.isEmpty()) { return; }
        for (var fighter : state.fighters.values()) {
            if (!fighter.targetable() || !fighter.items.stats().companion() || state.tick < fighter.nextCompanionTick) { continue; }
            if (state.bullets.size() >= MvpGameRules.MAX_BULLETS) { continue; }
            double x = Math.clamp(centerX(fighter) - 30, 8, state.roomSize.width() - 8);
            double y = centerY(fighter);
            var target = state.monsters.values().stream().min(java.util.Comparator.comparingDouble(
                    monster -> Math.hypot(monster.x - x, monster.y - y))).orElseThrow();
            double vx = target.x - x, vy = target.y - y, length = Math.max(1, Math.hypot(vx, vy));
            var stats = fighter.items.stats();
            var bullet = new Bullet("B" + ++state.bulletCounter, fighter.id, x, y,
                    vx / length * stats.shotSpeed(), vy / length * stats.shotSpeed(), null,
                    Math.max(1, (int) Math.round(stats.damage() * 0.4)), 0);
            bullet.range = stats.range();
            state.bullets.add(bullet);
            fighter.nextCompanionTick = state.tick + 40;
        }
    }

    // 발사체를 이동시키고 충돌하거나 사라진 발사체를 제거한다.
    private static void updateBullets(State state, MvpRoomTemplate template, List<GameDomainEvent> events) {
        var iterator = state.bullets.iterator();
        while (iterator.hasNext()) {
            Bullet bullet = iterator.next();
            if (!bullet.hostile()) {
                if (updateFriendlyBullet(state, bullet, template, events)) { iterator.remove(); }
                continue;
            }
            double endX = bullet.x + bullet.dx;
            double endY = bullet.y + bullet.dy;
            double wall = template.shotContact(bullet.x, bullet.y, bullet.dx, bullet.dy);
            boolean hit = hitPlayer(state, bullet, endX, endY, wall, events);
            if (hit || Double.isFinite(wall) || endX < 0 || endX > state.roomSize.width()
                    || endY < 0 || endY > state.roomSize.height()) {
                iterator.remove();
            } else {
                bullet.x = endX;
                bullet.y = endY;
            }
        }
    }

    // 플레이어 발사체의 이동 구간에서 몬스터와 장애물 충돌을 처리한다.
    private static boolean updateFriendlyBullet(State state, Bullet bullet, MvpRoomTemplate template, List<GameDomainEvent> events) {
        double speed = Math.hypot(bullet.dx, bullet.dy);
        double fraction = Math.min(1, (bullet.range - bullet.travelled) / Math.max(1, speed));
        double wall = template.shotContact(bullet.x, bullet.y, bullet.dx, bullet.dy);
        if (Double.isFinite(wall)) { fraction = Math.min(fraction, wall); }
        if (bullet.dx < 0) { fraction = Math.min(fraction, -bullet.x / bullet.dx); }
        if (bullet.dx > 0) { fraction = Math.min(fraction, (state.roomSize.width() - bullet.x) / bullet.dx); }
        if (bullet.dy < 0) { fraction = Math.min(fraction, -bullet.y / bullet.dy); }
        if (bullet.dy > 0) { fraction = Math.min(fraction, (state.roomSize.height() - bullet.y) / bullet.dy); }
        fraction = Math.clamp(fraction, 0, 1);
        double endX = bullet.x + bullet.dx * fraction, endY = bullet.y + bullet.dy * fraction;
        if (hitMonster(state, bullet, endX, endY, 1, events)) { return true; }
        bullet.x = endX; bullet.y = endY;
        bullet.travelled += speed * fraction;
        if (fraction < 1 || bullet.travelled >= bullet.range - 0.001) {
            if (!bullet.boomerang || bullet.returning) { return true; }
            bullet.returning = true;
            bullet.range = bullet.travelled;
            bullet.travelled = 0;
            bullet.dx = -bullet.dx; bullet.dy = -bullet.dy;
            bullet.damage = Math.max(1, bullet.damage / 2);
            bullet.remainingHits = bullet.maxHits;
            bullet.hitMonsters.clear();
            // 벽에 닿은 점에서 바로 되돌아오므로 다음 틱의 0거리 충돌을 피한다.
            bullet.x += bullet.dx / Math.max(1, speed) * 0.01;
            bullet.y += bullet.dy / Math.max(1, speed) * 0.01;
        }
        return false;
    }

    // 이동 구간에서 가장 먼저 닿는 몬스터를 찾아 피해와 처치를 처리한다.
    private static boolean hitMonster(State state, Bullet bullet, double endX, double endY, double first,
            List<GameDomainEvent> events) {
        while (bullet.remainingHits > 0) {
            Monster hit = null;
            double closest = first;
            for (Monster monster : state.monsters.values()) {
                if (bullet.hitMonsters.contains(monster.id)) { continue; }
                double radius = MvpGameRules.monsterHitRadius(monster.kind);
                double time = collisionTime(bullet.x, bullet.y, endX, endY, monster.x, monster.y, radius);
                if (time >= 0 && time < closest) { closest = time; hit = monster; }
            }
            if (hit == null) { return false; }
            if (hit.claudeAttack != null && hit.claudeAttack.invulnerable(state.tick)) { return true; }
            bullet.hitMonsters.add(hit.id);
            bullet.remainingHits--;
            hit.hp = Math.max(0, hit.hp - bullet.damage);
            if (hit.claudeAttack != null) { hit.claudeAttack.startSecondPhase(state.tick, hit.hp); }
            if (hit.hp == 0) {
                if (hit.bossAttack != null || hit.claudeAttack != null) {
                    for (String player : state.flawless.stream().sorted().toList()) {
                        state.bossRewards.add(new RewardGrant("clean-" + hit.id + "-" + player, player, 0,
                                Map.of("flawless-" + hit.kind, 1L)));
                    }
                }
                dropLoot(state, hit);
                state.monsters.remove(hit.id);
                events.add(new GameDomainEvent.MonsterKilled(state.stageId, hit.id, bullet.owner));
            }
        }
        return !bullet.boomerang;
    }

    // 적 발사체에 먼저 닿은 플레이어를 찾아 피해를 적용한다.
    private static boolean hitPlayer(State state, Bullet bullet, double endX, double endY, double first,
            List<GameDomainEvent> events) {
        Fighter hit = null;
        for (Fighter fighter : state.fighters.values()) {
            if (!fighter.targetable()) { continue; }
            double time = collisionTime(bullet.x, bullet.y, endX, endY,
                    centerX(fighter), centerY(fighter), MvpGameRules.PLAYER_SIZE / 2.0 + bullet.radius);
            if (time >= 0 && time < first) { first = time; hit = fighter; }
        }
        if (hit == null) { return false; }
        hurt(state, hit, bullet.damage, "PROJECTILE", events);
        return true;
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

    // 몬스터 종류에 맞는 이동과 공격을 한 틱 진행한다.
    private static void updateMonsters(State state, MvpRoomTemplate template, List<GameDomainEvent> events) {
        for (Monster monster : state.monsters.values()) {
            if (monster.sangchiMovement != null || monster.chickenMovement != null) {
                MvpWanderingMovement.Step step;
                if (monster.sangchiMovement != null) {
                    MvpDungeonMap.Direction target = monster.sangchiMovement.canCharge(state.tick)
                            ? chargeTarget(state, monster, template) : null;
                    step = monster.sangchiMovement.nextStep(state.tick, template, monster.x, monster.y, target);
                } else {
                    step = monster.chickenMovement.nextStep(state.tick, template, monster.x, monster.y);
                }
                monster.x += step.dx();
                monster.y += step.dy();
                for (Fighter fighter : state.fighters.values()) { touchPlayer(state, monster, fighter, events); }
                continue;
            }
            Fighter nearest = null;
            double distance = Double.POSITIVE_INFINITY;
            for (Fighter fighter : state.fighters.values()) {
                if (!fighter.targetable()) { continue; }
                double candidate = Math.hypot(centerX(fighter) - monster.x, centerY(fighter) - monster.y);
                if (candidate < distance) { nearest = fighter; distance = candidate; }
            }
            if (nearest == null) { continue; }
            double targetX = centerX(nearest);
            double targetY = centerY(nearest);
            if (monster.claudeAttack != null) {
                updateClaudeBoss(state, monster, template, targetX, targetY, events);
                continue;
            }
            if (monster.bossAttack != null) {
                updateBoss(state, monster, template, targetX, targetY, events);
                continue;
            }
            MvpNyangAttack attack = monster.nyangAttack;
            if (attack != null && (attack.active(state.tick)
                    || attack.tryStart(state.tick, template, monster.x, monster.y, targetX, targetY))) {
                MvpNyangAttack.Shot shot = attack.releasedAt(state.tick);
                if (shot != null && state.bullets.size() < MvpGameRules.MAX_BULLETS) {
                    state.bullets.add(new Bullet("B" + ++state.bulletCounter, monster.id,
                            shot.x(), shot.y(), shot.dx(), shot.dy(), shot.facing()));
                }
                continue;
            }
            double stopDistance = attack == null ? 0 : MvpNyangAttack.STOP_DISTANCE;
            double step = Math.min(distance - stopDistance, monster.speed);
            if (step > 0) {
                double x = monster.x + (targetX - monster.x) / distance * step;
                double y = monster.y + (targetY - monster.y) / distance * step;
                double radius = MvpGameRules.HIT_RADIUS;
                if (!template.blocksMovement(x - radius, monster.y - radius, radius * 2)) { monster.x = x; }
                if (!template.blocksMovement(monster.x - radius, y - radius, radius * 2)) { monster.y = y; }
            }
            if (attack == null) { touchPlayer(state, monster, nearest, events); }
        }
    }

    // VS Code 보스의 추적 이동과 공격 패턴을 진행한다.
    private static void updateBoss(State state, Monster monster, MvpRoomTemplate template,
            double targetX, double targetY, List<GameDomainEvent> events) {
        var attack = monster.bossAttack;
        if (attack.tryStart(state.tick, (int) Math.round(monster.x), (int) Math.round(monster.y), targetX, targetY)) {
            // 공격 동안 이 좌표를 고정해 예고, 화면 프레임과 서버 판정이 일치하게 한다.
            monster.x = Math.round(monster.x);
            monster.y = Math.round(monster.y);
        }
        if (attack.active(state.tick)) {
            var shots = attack.releasedAt(state.tick);
            if (state.bullets.size() + shots.size() <= MvpGameRules.MAX_BULLETS) {
                for (var shot : shots) {
                    state.bullets.add(new Bullet("B" + ++state.bulletCounter, monster.id,
                            shot.x(), shot.y(), shot.dx(), shot.dy(), shot.facing(),
                            MvpVscodeBossAttack.SHOT_DAMAGE, MvpVscodeBossAttack.SHOT_RADIUS));
                }
            }
            var ground = MvpVscodeBossAttack.ground(attack.pose(state.tick), (int) monster.x, (int) monster.y);
            for (Fighter player : state.fighters.values()) {
                if (player.hp == 0) { continue; }
                if (ground.stream().anyMatch(area -> area.hits(player.x, player.y, MvpGameRules.PLAYER_SIZE))) {
                    hurt(state, player, MvpVscodeBossAttack.GROUND_DAMAGE, "BOSS_ATTACK", events);
                }
            }
        } else {
            double distance = Math.hypot(targetX - monster.x, targetY - monster.y);
            double step = Math.min(monster.speed, distance - MvpVscodeBossAttack.STOP_DISTANCE);
            if (step > 0) {
                double radius = MvpVscodeBossAttack.HIT_RADIUS;
                double x = Math.clamp(monster.x + (targetX - monster.x) / distance * step, radius, state.roomSize.width() - radius);
                double y = Math.clamp(monster.y + (targetY - monster.y) / distance * step, radius,
                        state.roomSize.height() - MvpVscodeBossAttack.FEET_OFFSET);
                if (!template.blocksMovement(x - radius, monster.y - radius, radius * 2)) { monster.x = x; }
                if (!template.blocksMovement(monster.x - radius, y - radius, radius * 2)) { monster.y = y; }
            }
        }
        for (Fighter player : state.fighters.values()) {
            if (player.hp > 0 && Math.hypot(centerX(player) - monster.x, centerY(player) - monster.y)
                    <= MvpVscodeBossAttack.HIT_RADIUS + MvpGameRules.PLAYER_SIZE / 2.0) {
                hurt(state, player, MvpGameRules.CONTACT_DAMAGE, "CONTACT", events);
            }
        }
    }

    // 클로드 보스의 이동, 공격, 변신 상태와 피해를 갱신한다.
    private static void updateClaudeBoss(State state, Monster monster, MvpRoomTemplate template,
            double targetX, double targetY, List<GameDomainEvent> events) {
        var attack = monster.claudeAttack;
        if (attack.takeAttackCleanup()) {
            state.bullets.removeIf(bullet -> bullet.hostile() && bullet.owner.equals(monster.id));
            monster.x = Math.round(monster.x); monster.y = Math.round(monster.y);
        }
        if (attack.tryStart(state.tick, (int) Math.round(monster.x), (int) Math.round(monster.y), targetX, targetY)) {
            monster.x = Math.round(monster.x); monster.y = Math.round(monster.y);
        }
        if (attack.active(state.tick)) {
            var shots = attack.releasedAt(state.tick);
            if (state.bullets.size() + shots.size() <= MvpGameRules.MAX_BULLETS) {
                for (var shot : shots) {
                    state.bullets.add(new Bullet("B" + ++state.bulletCounter, monster.id,
                            shot.x(), shot.y(), shot.dx(), shot.dy(), shot.facing(),
                            MvpClaudeBossAttack.PAPER_DAMAGE, MvpClaudeBossAttack.PAPER_RADIUS));
                }
            }
            var pose = attack.pose(state.tick);
            var beam = MvpClaudeBossAttack.beam(pose, (int) monster.x, (int) monster.y);
            var pulses = MvpClaudeBossAttack.pulses(pose, (int) monster.x, (int) monster.y);
            for (Fighter player : state.fighters.values()) {
                if (player.hp == 0) { continue; }
                if (beam != null && beam.hits(player.x, player.y, MvpGameRules.PLAYER_SIZE)) {
                    hurt(state, player, MvpClaudeBossAttack.BEAM_DAMAGE, "BOSS_BEAM", events);
                } else if (pulses.stream().anyMatch(pulse -> pulse.hits(player.x, player.y, MvpGameRules.PLAYER_SIZE))) {
                    hurt(state, player, MvpClaudeBossAttack.SLAM_DAMAGE, "BOSS_SLAM", events);
                }
            }
        } else {
            double distance = Math.hypot(targetX - monster.x, targetY - monster.y);
            double step = Math.min(attack.walkSpeed(), distance - MvpClaudeBossAttack.STOP_DISTANCE);
            if (step > 0) {
                double radius = MvpClaudeBossAttack.HIT_RADIUS;
                double x = Math.clamp(monster.x + (targetX - monster.x) / distance * step, radius, state.roomSize.width() - radius);
                double y = Math.clamp(monster.y + (targetY - monster.y) / distance * step, radius,
                        state.roomSize.height() - MvpClaudeBossAttack.FEET_OFFSET);
                if (!template.blocksMovement(x - radius, monster.y - radius, radius * 2)) { monster.x = x; }
                if (!template.blocksMovement(monster.x - radius, y - radius, radius * 2)) { monster.y = y; }
            }
        }
        if (!attack.invulnerable(state.tick)) {
            for (Fighter player : state.fighters.values()) {
                if (player.hp > 0 && Math.hypot(centerX(player) - monster.x, centerY(player) - monster.y)
                        <= MvpClaudeBossAttack.HIT_RADIUS + MvpGameRules.PLAYER_SIZE / 2.0) {
                    hurt(state, player, MvpGameRules.CONTACT_DAMAGE, "CONTACT", events);
                }
            }
        }
    }

    // 상치가 돌진할 수 있는 플레이어 중 가장 가까운 대상을 고른다.
    private static MvpDungeonMap.Direction chargeTarget(State state, Monster monster, MvpRoomTemplate template) {
        MvpDungeonMap.Direction direction = null;
        double closest = Double.POSITIVE_INFINITY;
        for (Fighter fighter : state.fighters.values()) {
            if (!fighter.targetable()) { continue; }
            double x = centerX(fighter);
            double y = centerY(fighter);
            double distance = Math.hypot(x - monster.x, y - monster.y);
            if (distance >= closest) { continue; }
            MvpDungeonMap.Direction candidate = MvpSangchiMovement.alignedDirection(template, monster.x, monster.y, x, y);
            if (candidate != null) {
                direction = candidate;
                closest = distance;
            }
        }
        return direction;
    }

    // 몬스터 몸체에 닿은 플레이어에게 접촉 피해를 준다.
    private static void touchPlayer(State state, Monster monster, Fighter fighter, List<GameDomainEvent> events) {
        if (fighter.hp > 0 && Math.hypot(centerX(fighter) - monster.x, centerY(fighter) - monster.y)
                <= MvpGameRules.CONTACT_RADIUS) {
            hurt(state, fighter, MvpGameRules.CONTACT_DAMAGE, "CONTACT", events);
        }
    }

    // 무적 시간과 보호막을 확인해 피해를 적용하고 쓰러짐을 기록한다.
    private static void hurt(State state, Fighter fighter, int damage, String reason, List<GameDomainEvent> events) {
        if (fighter.away || state.tick < fighter.nextHurtTick) { return; }
        if (fighter.items.blockDamage()) {
            fighter.nextHurtTick = state.tick + MvpGameRules.HURT_COOLDOWN;
            return;
        }
        state.flawless.remove(fighter.id);
        fighter.hp = Math.max(0, fighter.hp - damage);
        fighter.nextHurtTick = state.tick + MvpGameRules.HURT_COOLDOWN;
        if (fighter.hp == 0) {
            if (fighter.items.revive()) {
                fighter.hp = Math.min(2 * MvpItemCatalog.HEALTH_CELL, fighter.items.stats().maxHp());
                fighter.nextHurtTick = state.tick + 40;
                state.pendingRevives.add(fighter.id);
                return;
            }
            fighter.stopMovement();
            events.add(new GameDomainEvent.PlayerDown(state.stageId, fighter.id, reason));
        }
    }

    // 상점에서 물약을 살 수 있는 환경과 골드가 있는지 확인한다.
    private static boolean canBuyPotion(State state, Fighter fighter) {
        return fighter.gold >= HEAL_PRICE && state.dungeon != null
                && MvpDungeonMap.room(state.rooms, state.dungeon.current().roomId()).kind() == DungeonLayout.Kind.SHOP;
    }

    // 플레이어의 가로 중심 좌표를 구한다.
    private static double centerX(Fighter fighter) { return fighter.x + MvpGameRules.PLAYER_SIZE / 2.0; }
    // 플레이어의 세로 중심 좌표를 구한다.
    private static double centerY(Fighter fighter) { return fighter.y + MvpGameRules.PLAYER_SIZE / 2.0; }

    // 경기를 종료하고 경기 골드와 참가자의 조작 상태를 비운다.
    private static void finishMatch(State state, GameSnapshot.Phase outcome) {
        state.phase = outcome;
        for (Fighter fighter : state.fighters.values()) { fighter.gold = 0; }
        clearControls(state);
    }

    // 방이나 스테이지 전환 전에 발사체와 참가자 조작을 비운다.
    private static void clearControls(State state) {
        state.bullets.clear();
        for (Fighter fighter : state.fighters.values()) {
            fighter.stopMovement();
            fighter.pendingShot = null;
        }
    }
}
