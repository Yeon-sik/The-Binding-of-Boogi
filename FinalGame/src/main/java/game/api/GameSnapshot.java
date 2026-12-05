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

    // 공개 게임 상태를 복사하고 틱, 스테이지, 개체 목록을 검증한다.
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

    // 아이템 제안 목록이 비어 있는 스냅샷을 만든다.
    public GameSnapshot(long tick, Phase phase, int stageId, List<Player> players,
            List<Monster> monsters, List<Bullet> bullets, List<Pickup> pickups, Dungeon dungeon) {
        this(tick, phase, stageId, players, monsters, bullets, pickups, dungeon, List.of());
    }

    // 픽업과 던전 정보가 없는 기본 스냅샷을 만든다.
    public GameSnapshot(long tick, Phase phase, int stageId, List<Player> players,
            List<Monster> monsters, List<Bullet> bullets) {
        this(tick, phase, stageId, players, monsters, bullets, List.of(), null);
    }

    // 픽업을 포함하고 던전 정보가 없는 스냅샷을 만든다.
    public GameSnapshot(long tick, Phase phase, int stageId, List<Player> players,
            List<Monster> monsters, List<Bullet> bullets, List<Pickup> pickups) {
        this(tick, phase, stageId, players, monsters, bullets, pickups, null);
    }

    // 던전 정보가 있고 픽업이 없는 스냅샷을 만든다.
    public GameSnapshot(long tick, Phase phase, int stageId, List<Player> players,
            List<Monster> monsters, List<Bullet> bullets, Dungeon dungeon) {
        this(tick, phase, stageId, players, monsters, bullets, List.of(), dungeon);
    }

    // 현재 던전 방의 방문 정보를 반환한다.
    public RoomVisit roomVisit() { return dungeon == null ? null : dungeon.current(); }

    public record RoomVisit(String roomId, long number) {
        // 방 ID와 양수인 방문 회차를 확인한다.
        public RoomVisit {
            ContractIds.token(roomId, "dungeon room ID");
            if (number < 1) { throw new IllegalArgumentException("Room visit must be positive"); }
        }
    }

    public record Dungeon(RoomVisit current, Set<String> visitedRooms, Set<String> clearedRooms, DungeonLayout layout) {
        // 방 방문 및 정리 기록을 복사하고 던전 상태를 검사한다.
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

        // 별도 방 배치 없이 던전 상태를 만든다.
        public Dungeon(RoomVisit current, Set<String> visitedRooms, Set<String> clearedRooms) {
            this(current, visitedRooms, clearedRooms, null);
        }

        // 배치 정보 없이 새 스테이지의 던전 상태를 만든다.
        public static Dungeon beginStage(RoomVisit first, Dungeon previous) {
            return beginStage(first, previous, null);
        }

        // 이전 방문 회차를 이어 새 스테이지의 첫 방을 기록한다.
        public static Dungeon beginStage(RoomVisit first, Dungeon previous, DungeonLayout layout) {
            long lastVisit = previous == null ? 0 : previous.current.number();
            if (first.number() - 1 != lastVisit) { throw new IllegalArgumentException("Unexpected first room visit"); }
            if (layout != null && !layout.cells().getFirst().id().equals(first.roomId())) {
                throw new IllegalArgumentException("Unexpected dungeon entrance");
            }
            return new Dungeon(first, Set.of(first.roomId()), Set.of(), layout);
        }

        // 다음 방으로 이동할 수 있는지 검사하고 방문 기록을 갱신한다.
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

        // 현재 방을 정리한 것으로 기록한다.
        public Dungeon clearCurrent() {
            Set<String> cleared = new HashSet<>(clearedRooms);
            if (!cleared.add(current.roomId())) { throw new IllegalArgumentException("Room already cleared"); }
            return new Dungeon(current, visitedRooms, cleared, layout);
        }
    }

    public enum Phase {
        RUNNING, TRANSITION, CLEARED, FAILED, ABORTED;

        // 경기가 승리, 실패 또는 중단 상태인지 확인한다.
        public boolean terminal() {
            return this == CLEARED || this == FAILED || this == ABORTED;
        }
    }

    public record Player(String playerId, int x, int y, int hp, int maxHp, long gold, int potions,
            List<String> items, int shield) {
        public static final int NO_INVENTORY = -1;
        // 장착 아이템과 보호막이 없는 플레이어 상태를 만든다.
        public Player(String playerId, int x, int y, int hp, int maxHp, long gold, int potions) {
            this(playerId, x, y, hp, maxHp, gold, potions, List.of(), 0);
        }
        // 골드를 포함하고 물약 인벤토리가 없는 플레이어 상태를 만든다.
        public Player(String playerId, int x, int y, int hp, int maxHp, long gold) {
            this(playerId, x, y, hp, maxHp, gold, NO_INVENTORY);
        }
        // 골드가 0인 기본 플레이어 상태를 만든다.
        public Player(String playerId, int x, int y, int hp, int maxHp) { this(playerId, x, y, hp, maxHp, 0); }

        // 공개 플레이어 상태의 체력, 골드, 물약과 아이템을 검사한다.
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

    /** 개인 선택지, 공유 상품 또는 무료 드롭. 공유 항목은 먼저 획득한 한 명에게만 지급한다. */
    public record ItemOffer(String entityId, String itemId, int x, int y, long price, String ownerPlayerId) {
        // 화면에 공개할 아이템의 ID, 가격, 소유자를 검사한다.
        public ItemOffer {
            if (entityId == null || !entityId.matches("I[1-9][0-9]*") || price < 0 || price > 1000) {
                throw new IllegalArgumentException("Invalid item offer");
            }
            ContractIds.token(itemId, "run item ID");
            if (ownerPlayerId != null) { ContractIds.player(ownerPlayerId); }
        }
        // 소유자가 지정되지 않은 무료 드롭인지 확인한다.
        public boolean drop() { return price == 0 && ownerPlayerId == null; }
        // 지정한 플레이어에게 공개된 아이템인지 확인한다.
        public boolean availableTo(String playerId) { return ownerPlayerId == null || ownerPlayerId.equals(playerId); }
    }

    public enum Facing { DOWN, LEFT, RIGHT, UP }

    public record MonsterAttack(Facing facing, int frame) {
        // 몬스터 공격의 방향과 애니메이션 프레임을 검사한다.
        public MonsterAttack {
            Objects.requireNonNull(facing);
            if (frame < 0) { throw new IllegalArgumentException("Attack frame must be nonnegative"); }
        }
    }

    public record Monster(String entityId, String kindId, int x, int y, int hp, int maxHp, MonsterAttack attack) {
        // 몬스터의 ID, 종류, 체력을 검사한다.
        public Monster {
            ContractIds.monster(entityId);
            ContractIds.token(kindId, "monster kind");
            checkHp(hp, maxHp);
        }

        // 공격 동작 정보가 없는 몬스터 상태를 만든다.
        public Monster(String entityId, String kindId, int x, int y, int hp, int maxHp) {
            this(entityId, kindId, x, y, hp, maxHp, null);
        }
    }

    public record Bullet(String entityId, String ownerId, int x, int y, Facing facing) {
        // 발사체 방향 유무에 따라 몬스터 또는 플레이어 소유자를 검사한다.
        public Bullet {
            ContractIds.bullet(entityId);
            if (facing == null) { ContractIds.player(ownerId); }
            else { ContractIds.monster(ownerId); }
        }

        // 플레이어가 쏜 발사체의 공개 상태를 만든다.
        public Bullet(String entityId, String ownerPlayerId, int x, int y) {
            this(entityId, ownerPlayerId, x, y, null);
        }

        // 몬스터가 쏜 적대 발사체인지 확인한다.
        public boolean hostile() { return facing != null; }
        // 발사체를 쏜 플레이어의 ID를 반환한다.
        public String ownerPlayerId() { return hostile() ? null : ownerId; }
    }

    /** 서버가 아직 획득되지 않았다고 확정한 골드. 좌표는 원의 중심이다. */
    public record Pickup(String entityId, int x, int y, long gold) {
        // 주울 수 있는 골드의 ID와 양을 검사한다.
        public Pickup {
            if (entityId == null || !entityId.matches("G[1-9][0-9]*") || gold <= 0) {
                throw new IllegalArgumentException("Invalid gold pickup");
            }
        }
    }

    // 체력이 0과 최대 체력 사이인지 확인한다.
    private static void checkHp(int hp, int maxHp) {
        if (maxHp <= 0 || hp < 0 || hp > maxHp) {
            throw new IllegalArgumentException("HP must be between 0 and maxHp");
        }
    }
}
