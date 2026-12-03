import java.util.List;
import java.util.Objects;

/**
 * B가 확정한 의미만 담는다. 방·경기·틱·순번·해시는 A가 봉투에 붙인다.
 * MATCH_STARTED만 stageId 0이고 나머지는 1 이상이다. 사유는 B가 정하는 식별자(영문·숫자·밑줄·하이픈 1~32자)다.
 */
public sealed interface GameDomainEvent {
    int stageId();

    record MatchStarted(List<String> playerIds, int totalStages) implements GameDomainEvent {
        public MatchStarted {
            playerIds = ContractIds.players(playerIds);
            if (totalStages < 1) { throw new IllegalArgumentException("A match needs at least one stage"); }
        }

        @Override
        public int stageId() { return 0; }
    }

    record StageStarted(int stageId, String definitionId, DungeonLayout layout) implements GameDomainEvent {
        public StageStarted {
            ContractIds.stage(stageId);
            ContractIds.token(definitionId, "stage definition ID");
        }

        public StageStarted(int stageId, String definitionId) { this(stageId, definitionId, null); }
    }

    record DungeonRoomDiscovered(int stageId, GameSnapshot.RoomVisit visit) implements GameDomainEvent {
        public DungeonRoomDiscovered {
            ContractIds.stage(stageId);
            Objects.requireNonNull(visit);
        }
    }

    record DungeonRoomCleared(int stageId, GameSnapshot.RoomVisit visit) implements GameDomainEvent {
        public DungeonRoomCleared {
            ContractIds.stage(stageId);
            Objects.requireNonNull(visit);
        }
    }

    record ItemAcquired(int stageId, String playerId, String sourceId, String itemId, long paidGold) implements GameDomainEvent {
        public ItemAcquired {
            ContractIds.stage(stageId);
            ContractIds.player(playerId);
            if (sourceId == null || !sourceId.matches("I[1-9][0-9]*") || paidGold < 0) {
                throw new IllegalArgumentException("Invalid item acquisition");
            }
            ContractIds.token(itemId, "run item ID");
        }
    }

    record DungeonRoomReset(int stageId, GameSnapshot.RoomVisit visit) implements GameDomainEvent {
        public DungeonRoomReset { ContractIds.stage(stageId); Objects.requireNonNull(visit); }
    }

    record MonsterSpawned(int stageId, String entityId, String kindId,
            int x, int y, int maxHp) implements GameDomainEvent {
        public MonsterSpawned {
            ContractIds.stage(stageId);
            ContractIds.monster(entityId);
            ContractIds.token(kindId, "monster kind");
            if (maxHp <= 0) { throw new IllegalArgumentException("Spawned monster needs positive maxHp"); }
        }
    }

    record MonsterKilled(int stageId, String entityId, String killerPlayerId) implements GameDomainEvent {
        public MonsterKilled {
            ContractIds.stage(stageId);
            ContractIds.monster(entityId);
            ContractIds.player(killerPlayerId);
        }
    }

    record PlayerDown(int stageId, String playerId, String reason) implements GameDomainEvent {
        public PlayerDown {
            ContractIds.stage(stageId);
            ContractIds.player(playerId);
            ContractIds.token(reason, "player down reason");
        }
    }

    record StageCleared(int stageId) implements GameDomainEvent {
        public StageCleared { ContractIds.stage(stageId); }
    }

    record MatchCleared(int stageId) implements GameDomainEvent {
        public MatchCleared { ContractIds.stage(stageId); }
    }

    record MatchFailed(int stageId, String reason) implements GameDomainEvent {
        public MatchFailed {
            ContractIds.stage(stageId);
            ContractIds.token(reason, "match failure reason");
        }
    }

    record MatchAborted(int stageId, GameModule.AbortReason reason) implements GameDomainEvent {
        public MatchAborted {
            ContractIds.stage(stageId);
            Objects.requireNonNull(reason);
        }
    }
}
