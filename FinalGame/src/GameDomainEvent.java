import java.util.List;

/** B가 확정한 의미만 담는다. 방·경기·틱·순번·해시는 A가 봉투에 붙인다. */
public sealed interface GameDomainEvent {
    int stageId();

    record MatchStarted(List<String> playerIds, int totalStages) implements GameDomainEvent {
        public MatchStarted {
            playerIds = List.copyOf(playerIds);
        }

        @Override
        public int stageId() { return 0; }
    }

    record StageStarted(int stageId, String definitionId) implements GameDomainEvent { }

    record MonsterSpawned(int stageId, String entityId, String kindId,
            int x, int y, int maxHp) implements GameDomainEvent { }

    record MonsterKilled(int stageId, String entityId, String killerPlayerId) implements GameDomainEvent { }

    record PlayerDown(int stageId, String playerId, String reason) implements GameDomainEvent { }

    record StageCleared(int stageId) implements GameDomainEvent { }

    record MatchCleared(int stageId) implements GameDomainEvent { }

    record MatchFailed(int stageId, String reason) implements GameDomainEvent { }

    record MatchAborted(int stageId, GameModule.AbortReason reason) implements GameDomainEvent { }
}
