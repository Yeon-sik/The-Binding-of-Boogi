import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/** B가 만드는 읽기 전용 화면 상태. 전투 규칙, 원장, Swing에 의존하지 않는다. */
public record GameSnapshot(long tick, Phase phase, int stageId,
        List<Player> players, List<Monster> monsters, List<Bullet> bullets, List<Pickup> pickups, Dungeon dungeon,
        List<ItemOffer> itemOffers) {
    public static final int MAX_MONSTERS = 16;
    public static final int MAX_BULLETS = 16;

    public GameSnapshot {
        Objects.requireNonNull(phase);
        if (tick < 0) { throw new IllegalArgumentException("Snapshot tick must be nonnegative"); }
        ContractIds.stage(stageId);
        players = List.copyOf(players);
        monsters = List.copyOf(monsters);
        bullets = List.copyOf(bullets);
        pickups = List.copyOf(pickups);
        itemOffers = List.copyOf(itemOffers);
        if (itemOffers.size() > 12) { throw new IllegalArgumentException("Too many item offers"); }
        ContractIds.distinct(itemOffers.stream().map(ItemOffer::entityId).toList(), "item offer IDs");
        ContractIds.distinct(pickups.stream().map(Pickup::entityId).toList(), "pickup IDs");
        ContractIds.distinct(players.stream().map(Player::playerId).toList(), "player IDs");
        // 몬스터·총알 ID는 경기 안에서 유일하다(CONTRACT 3절).
        ContractIds.distinct(Stream.concat(monsters.stream().map(Monster::entityId),
                bullets.stream().map(Bullet::entityId)).toList(), "entity IDs");
    }

    public GameSnapshot(long tick, Phase phase, int stageId, List<Player> players,
            List<Monster> monsters, List<Bullet> bullets, List<Pickup> pickups, Dungeon dungeon) {
        this(tick, phase, stageId, players, monsters, bullets, pickups, dungeon, List.of());
    }

    public GameSnapshot(long tick, Phase phase, int stageId, List<Player> players,
            List<Monster> monsters, List<Bullet> bullets) {
        this(tick, phase, stageId, players, monsters, bullets, List.of(), null);
    }

    public GameSnapshot(long tick, Phase phase, int stageId, List<Player> players,
            List<Monster> monsters, List<Bullet> bullets, List<Pickup> pickups) {
        this(tick, phase, stageId, players, monsters, bullets, pickups, null);
    }

    public GameSnapshot(long tick, Phase phase, int stageId, List<Player> players,
            List<Monster> monsters, List<Bullet> bullets, Dungeon dungeon) {
        this(tick, phase, stageId, players, monsters, bullets, List.of(), dungeon);
    }

    public RoomVisit roomVisit() { return dungeon == null ? null : dungeon.current(); }

    public record RoomVisit(String roomId, long number) {
        public RoomVisit {
            ContractIds.token(roomId, "dungeon room ID");
            if (number < 1) { throw new IllegalArgumentException("Room visit must be positive"); }
        }
    }

    public record Dungeon(RoomVisit current, Set<String> visitedRooms, Set<String> clearedRooms, DungeonLayout layout) {
        public Dungeon {
            Objects.requireNonNull(current);
            visitedRooms = Set.copyOf(visitedRooms);
            clearedRooms = Set.copyOf(clearedRooms);
            visitedRooms.forEach(id -> ContractIds.token(id, "dungeon room ID"));
            if (!visitedRooms.contains(current.roomId()) || !visitedRooms.containsAll(clearedRooms)) {
                throw new IllegalArgumentException("Current and cleared rooms must have been visited");
            }
            if (layout != null) { visitedRooms.forEach(layout::cell); }
        }

        public Dungeon(RoomVisit current, Set<String> visitedRooms, Set<String> clearedRooms) {
            this(current, visitedRooms, clearedRooms, null);
        }

        public static Dungeon beginStage(RoomVisit first, Dungeon previous) {
            return beginStage(first, previous, null);
        }

        public static Dungeon beginStage(RoomVisit first, Dungeon previous, DungeonLayout layout) {
            long lastVisit = previous == null ? 0 : previous.current.number();
            if (first.number() - 1 != lastVisit) { throw new IllegalArgumentException("Unexpected first room visit"); }
            if (layout != null && !layout.cells().getFirst().id().equals(first.roomId())) {
                throw new IllegalArgumentException("Unexpected dungeon entrance");
            }
            return new Dungeon(first, Set.of(first.roomId()), Set.of(), layout);
        }

        public Dungeon enter(RoomVisit next) {
            if (next.number() - 1 != current.number() || next.roomId().equals(current.roomId())
                    || !clearedRooms.contains(current.roomId())
                    || layout != null && !layout.connects(current.roomId(), next.roomId())) {
                throw new IllegalArgumentException("Unexpected room transition");
            }
            Set<String> visited = new HashSet<>(visitedRooms);
            visited.add(next.roomId());
            return new Dungeon(next, visited, clearedRooms, layout);
        }

        public Dungeon clearCurrent() {
            Set<String> cleared = new HashSet<>(clearedRooms);
            if (!cleared.add(current.roomId())) { throw new IllegalArgumentException("Room already cleared"); }
            return new Dungeon(current, visitedRooms, cleared, layout);
        }
    }

    public enum Phase {
        RUNNING, TRANSITION, CLEARED, FAILED, ABORTED;

        public boolean terminal() {
            return this == CLEARED || this == FAILED || this == ABORTED;
        }
    }

    public record Player(String playerId, int x, int y, int hp, int maxHp, long gold, int potions,
            List<String> items, int shield) {
        public static final int NO_INVENTORY = -1;
        public Player(String playerId, int x, int y, int hp, int maxHp, long gold, int potions) {
            this(playerId, x, y, hp, maxHp, gold, potions, List.of(), 0);
        }
        public Player(String playerId, int x, int y, int hp, int maxHp, long gold) {
            this(playerId, x, y, hp, maxHp, gold, NO_INVENTORY);
        }
        public Player(String playerId, int x, int y, int hp, int maxHp) { this(playerId, x, y, hp, maxHp, 0); }

        public Player {
            ContractIds.player(playerId);
            checkHp(hp, maxHp);
            if (gold < 0) { throw new IllegalArgumentException("Negative match gold"); }
            if (potions < NO_INVENTORY) { throw new IllegalArgumentException("Invalid potion count"); }
            items = List.copyOf(items);
            if (items.size() > 20 || shield < 0 || shield > 1) { throw new IllegalArgumentException("Invalid run inventory"); }
            items.forEach(item -> ContractIds.token(item, "run item ID"));
            ContractIds.distinct(items, "run item IDs");
        }
    }

    /** 개인 무료 선택지 또는 품절되는 공유 상품. ownerPlayerId가 null이면 누구나 구매한다. */
    public record ItemOffer(String entityId, String itemId, int x, int y, long price, String ownerPlayerId) {
        public ItemOffer {
            if (entityId == null || !entityId.matches("I[1-9][0-9]*") || price < 0 || price > 1000) {
                throw new IllegalArgumentException("Invalid item offer");
            }
            ContractIds.token(itemId, "run item ID");
            if (ownerPlayerId != null) { ContractIds.player(ownerPlayerId); }
        }
        public boolean drop() { return price == 0 && ownerPlayerId == null; }
        public boolean availableTo(String playerId) { return ownerPlayerId == null || ownerPlayerId.equals(playerId); }
    }

    public enum Facing { DOWN, LEFT, RIGHT, UP }

    public record MonsterAttack(Facing facing, int frame) {
        public MonsterAttack {
            Objects.requireNonNull(facing);
            if (frame < 0) { throw new IllegalArgumentException("Attack frame must be nonnegative"); }
        }
    }

    public record Monster(String entityId, String kindId, int x, int y, int hp, int maxHp, MonsterAttack attack) {
        public Monster {
            ContractIds.monster(entityId);
            ContractIds.token(kindId, "monster kind");
            checkHp(hp, maxHp);
        }

        public Monster(String entityId, String kindId, int x, int y, int hp, int maxHp) {
            this(entityId, kindId, x, y, hp, maxHp, null);
        }
    }

    public record Bullet(String entityId, String ownerId, int x, int y, Facing facing) {
        public Bullet {
            ContractIds.bullet(entityId);
            if (facing == null) { ContractIds.player(ownerId); }
            else { ContractIds.monster(ownerId); }
        }

        public Bullet(String entityId, String ownerPlayerId, int x, int y) {
            this(entityId, ownerPlayerId, x, y, null);
        }

        public boolean hostile() { return facing != null; }
        public String ownerPlayerId() { return hostile() ? null : ownerId; }
    }

    /** 서버가 아직 획득되지 않았다고 확정한 골드. 좌표는 원의 중심이다. */
    public record Pickup(String entityId, int x, int y, long gold) {
        public Pickup {
            if (entityId == null || !entityId.matches("G[1-9][0-9]*") || gold <= 0) {
                throw new IllegalArgumentException("Invalid gold pickup");
            }
        }
    }

    private static void checkHp(int hp, int maxHp) {
        if (maxHp <= 0 || hp < 0 || hp > maxHp) {
            throw new IllegalArgumentException("HP must be between 0 and maxHp");
        }
    }
}
