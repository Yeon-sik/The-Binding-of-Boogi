import java.util.List;

/**
 * B가 게임 모듈과 함께 제공하는 경기 구성: 규칙 버전과 스테이지 정의 ID의 순서.
 * A는 구성 지점에서 모듈과 이 값을 함께 받아 MatchSetup을 만든다. 스테이지 수·배치 변경은 B의 값만 바꾼다.
 */
public record MatchPlan(String rulesVersion, List<String> stageDefinitionIds) {
    // 규칙 버전과 사용할 스테이지 ID 목록을 검사한다.
    public MatchPlan {
        ContractIds.token(rulesVersion, "rules version");
        stageDefinitionIds = ContractIds.tokens(stageDefinitionIds, "stage definition ID");
    }

    /** 방·경기·참가자·시작 틱은 A가 채운다. */
    public MatchSetup setup(String roomId, String matchId, List<String> playerIds, long startTick) {
        return new MatchSetup(roomId, matchId, rulesVersion, playerIds, stageDefinitionIds, startTick);
    }
}
