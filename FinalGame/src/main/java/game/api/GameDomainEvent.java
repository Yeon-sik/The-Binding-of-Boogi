import java.util.List;
import java.util.Objects;

/**
 * B가 확정한 의미만 담는다. 방·경기·틱·순번·해시는 A가 봉투에 붙인다.
 * MATCH_STARTED만 stageId 0이고 나머지는 1 이상이다. 사유는 B가 정하는 식별자(영문·숫자·밑줄·하이픈 1~32자)다.
 */
public sealed interface GameDomainEvent {
    // 이벤트가 속한 스테이지 ID를 반환한다.
    int stageId();

    record MatchStarted(List<String> playerIds, int totalStages) implements GameDomainEvent {
        // 경기 시작에 기록할 참가자 목록과 스테이지 수를 확인한다.
        public MatchStarted {
            playerIds = ContractIds.players(playerIds);
            if (totalStages < 1) { throw new IllegalArgumentException("A match needs at least one stage"); }
        }

        // 경기 시작 이벤트에 스테이지가 아직 없음을 나타낸다.
        @Override
        public int stageId() { return 0; }
    }

    record StageStarted(int stageId, String definitionId, DungeonLayout layout) implements GameDomainEvent {
        // 시작한 스테이지의 번호와 정의 ID를 검사한다.
        public StageStarted {
            ContractIds.stage(stageId);
            ContractIds.token(definitionId, "stage definition ID");
        }

        // 던전 배치가 없는 스테이지 시작 이벤트를 만든다.
        public StageStarted(int stageId, String definitionId) { this(stageId, definitionId, null); }
    }

    record DungeonRoomDiscovered(int stageId, GameSnapshot.RoomVisit visit) implements GameDomainEvent {
        // 발견한 방의 스테이지 번호와 방문 정보를 확인한다.
        public DungeonRoomDiscovered {
            ContractIds.stage(stageId);
            Objects.requireNonNull(visit);
        }
    }

    record DungeonRoomCleared(int stageId, GameSnapshot.RoomVisit visit) implements GameDomainEvent {
        // 정리한 방의 스테이지 번호와 방문 정보를 확인한다.
        public DungeonRoomCleared {
            ContractIds.stage(stageId);
            Objects.requireNonNull(visit);
        }
    }

    record ItemAcquired(int stageId, String playerId, String sourceId, String itemId, long paidGold) implements GameDomainEvent {
        // 아이템 획득 이벤트의 플레이어, 아이템, 가격을 검사한다.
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
        // 초기화한 방의 스테이지 번호와 방문 정보를 확인한다.
        public DungeonRoomReset { ContractIds.stage(stageId); Objects.requireNonNull(visit); }
    }

    record MonsterSpawned(int stageId, String entityId, String kindId,
            int x, int y, int maxHp) implements GameDomainEvent {
        // 등장한 몬스터의 ID, 종류, 최대 체력을 검사한다.
        public MonsterSpawned {
            ContractIds.stage(stageId);
            ContractIds.monster(entityId);
            ContractIds.token(kindId, "monster kind");
            if (maxHp <= 0) { throw new IllegalArgumentException("Spawned monster needs positive maxHp"); }
        }
    }

    record MonsterKilled(int stageId, String entityId, String killerPlayerId) implements GameDomainEvent {
        // 쓰러진 몬스터와 처치한 플레이어의 ID를 검사한다.
        public MonsterKilled {
            ContractIds.stage(stageId);
            ContractIds.monster(entityId);
            ContractIds.player(killerPlayerId);
        }
    }

    record PlayerDown(int stageId, String playerId, String reason) implements GameDomainEvent {
        // 쓰러진 플레이어와 쓰러진 이유를 검사한다.
        public PlayerDown {
            ContractIds.stage(stageId);
            ContractIds.player(playerId);
            ContractIds.token(reason, "player down reason");
        }
    }

    record StageCleared(int stageId) implements GameDomainEvent {
        // 완료한 스테이지의 번호를 검사한다.
        public StageCleared { ContractIds.stage(stageId); }
    }

    record MatchCleared(int stageId) implements GameDomainEvent {
        // 경기 승리를 확정한 스테이지의 번호를 검사한다.
        public MatchCleared { ContractIds.stage(stageId); }
    }

    record MatchFailed(int stageId, String reason) implements GameDomainEvent {
        // 경기 실패가 난 스테이지와 실패 사유를 검사한다.
        public MatchFailed {
            ContractIds.stage(stageId);
            ContractIds.token(reason, "match failure reason");
        }
    }

    record MatchAborted(int stageId, GameModule.AbortReason reason) implements GameDomainEvent {
        // 경기를 중단한 스테이지와 중단 사유를 검사한다.
        public MatchAborted {
            ContractIds.stage(stageId);
            Objects.requireNonNull(reason);
        }
    }
}
