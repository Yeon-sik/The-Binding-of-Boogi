import java.util.HashSet;
import java.util.List;

/** 경기 시작 시 고정하는 값. 스테이지 정의 ID는 B의 고정 RuleSet을 참조한다. */
public record MatchSetup(String roomId, String matchId, String rulesVersion,
        List<String> playerIds, List<String> stageDefinitionIds, long startTick) {
    public MatchSetup {
        if (roomId == null || !roomId.matches("R[1-9][0-9]*")
                || matchId == null || !matchId.matches("[0-9a-f]{32}")
                || rulesVersion == null || !rulesVersion.matches("[A-Za-z0-9_-]{1,32}")
                || startTick < 0) {
            throw new IllegalArgumentException("Invalid match identity or start tick");
        }
        playerIds = List.copyOf(playerIds);
        stageDefinitionIds = List.copyOf(stageDefinitionIds);
        if (playerIds.isEmpty() || new HashSet<>(playerIds).size() != playerIds.size()
                || playerIds.stream().anyMatch(id -> !id.matches("P[1-9][0-9]*"))) {
            throw new IllegalArgumentException("Distinct participant IDs are required");
        }
        if (stageDefinitionIds.isEmpty()
                || stageDefinitionIds.stream().anyMatch(id -> !id.matches("[A-Za-z0-9_-]{1,32}"))) {
            throw new IllegalArgumentException("Stage definition IDs are required");
        }
    }
}
