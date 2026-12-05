import java.util.List;

/** 경기 시작 시 고정하는 값. 규칙 버전·스테이지 정의 ID는 B의 MatchPlan에서, 나머지는 A가 채운다. */
public record MatchSetup(String roomId, String matchId, String rulesVersion,
        List<String> playerIds, List<String> stageDefinitionIds, long startTick) {
    // 경기를 시작하는 데 필요한 ID, 참가자, 스테이지를 검사한다.
    public MatchSetup {
        ContractIds.room(roomId);
        ContractIds.uuid(matchId, "match ID");
        ContractIds.token(rulesVersion, "rules version");
        if (startTick < 0) { throw new IllegalArgumentException("Start tick must be nonnegative"); }
        playerIds = ContractIds.players(playerIds);
        stageDefinitionIds = ContractIds.tokens(stageDefinitionIds, "stage definition ID");
    }
}
