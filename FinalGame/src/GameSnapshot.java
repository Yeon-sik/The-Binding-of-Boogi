import java.util.List;
import java.util.Objects;

/** B가 만드는 읽기 전용 화면 상태. 전투 규칙, 원장, Swing에 의존하지 않는다. */
public record GameSnapshot(long tick, Phase phase, int stageId,
        List<Player> players, List<Monster> monsters, List<Bullet> bullets) {
    public GameSnapshot {
        Objects.requireNonNull(phase);
        if (tick < 0 || stageId < 1) {
            throw new IllegalArgumentException("Snapshot requires a started stage and nonnegative tick");
        }
        players = List.copyOf(players);
        monsters = List.copyOf(monsters);
        bullets = List.copyOf(bullets);
    }

    public enum Phase {
        RUNNING, TRANSITION, CLEARED, FAILED, ABORTED;

        public boolean terminal() {
            return this == CLEARED || this == FAILED || this == ABORTED;
        }
    }

    public record Player(String playerId, int x, int y, int hp, int maxHp) {
        public Player {
            Objects.requireNonNull(playerId);
            checkHp(hp, maxHp);
        }
    }

    public record Monster(String entityId, String kindId, int x, int y, int hp, int maxHp) {
        public Monster {
            Objects.requireNonNull(entityId);
            Objects.requireNonNull(kindId);
            checkHp(hp, maxHp);
        }
    }

    public record Bullet(String entityId, String ownerPlayerId, int x, int y) {
        public Bullet {
            Objects.requireNonNull(entityId);
            Objects.requireNonNull(ownerPlayerId);
        }
    }

    private static void checkHp(int hp, int maxHp) {
        if (maxHp <= 0 || hp < 0 || hp > maxHp) {
            throw new IllegalArgumentException("HP must be between 0 and maxHp");
        }
    }
}
