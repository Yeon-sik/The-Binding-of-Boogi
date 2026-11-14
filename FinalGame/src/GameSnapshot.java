import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/** B가 만드는 읽기 전용 화면 상태. 전투 규칙, 원장, Swing에 의존하지 않는다. */
public record GameSnapshot(long tick, Phase phase, int stageId,
        List<Player> players, List<Monster> monsters, List<Bullet> bullets, List<Pickup> pickups) {
    public GameSnapshot(long tick, Phase phase, int stageId,
            List<Player> players, List<Monster> monsters, List<Bullet> bullets) {
        this(tick, phase, stageId, players, monsters, bullets, List.of());
    }

    public GameSnapshot {
        Objects.requireNonNull(phase);
        if (tick < 0) { throw new IllegalArgumentException("Snapshot tick must be nonnegative"); }
        ContractIds.stage(stageId);
        players = List.copyOf(players);
        monsters = List.copyOf(monsters);
        bullets = List.copyOf(bullets);
        pickups = List.copyOf(pickups);
        ContractIds.distinct(pickups.stream().map(Pickup::entityId).toList(), "pickup IDs");
        ContractIds.distinct(players.stream().map(Player::playerId).toList(), "player IDs");
        // 몬스터·총알 ID는 경기 안에서 유일하다(CONTRACT 3절).
        ContractIds.distinct(Stream.concat(monsters.stream().map(Monster::entityId),
                bullets.stream().map(Bullet::entityId)).toList(), "entity IDs");
    }

    public enum Phase {
        RUNNING, TRANSITION, CLEARED, FAILED, ABORTED;

        public boolean terminal() {
            return this == CLEARED || this == FAILED || this == ABORTED;
        }
    }

    public record Player(String playerId, int x, int y, int hp, int maxHp) {
        public Player {
            ContractIds.player(playerId);
            checkHp(hp, maxHp);
        }
    }

    public record Monster(String entityId, String kindId, int x, int y, int hp, int maxHp) {
        public Monster {
            ContractIds.monster(entityId);
            ContractIds.token(kindId, "monster kind");
            checkHp(hp, maxHp);
        }
    }

    public record Bullet(String entityId, String ownerPlayerId, int x, int y) {
        public Bullet {
            ContractIds.bullet(entityId);
            ContractIds.player(ownerPlayerId);
        }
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
