package networkgame.game.api;

import java.util.List;

// 게임 시작 시 한 번 정한 방·경기·참가자 정보를 GameModule.start에 전달한다.
/** 경기 시작 시 고정하는 값. 규칙 버전·스테이지 정의 ID는 B의 MatchPlan에서, 나머지는 A가 채운다. */
public record MatchSetup(String roomId, String matchId, String rulesVersion,
        List<String> playerIds, List<String> stageDefinitionIds, long startTick) {
    // 시작 틱과 식별자 형식을 검사하고, 입력 목록을 검증된 사본으로 보관한다.
    public MatchSetup {
        ContractIds.room(roomId);
        ContractIds.uuid(matchId, "match ID");
        ContractIds.token(rulesVersion, "rules version");
        if (startTick < 0) { throw new IllegalArgumentException("Start tick must be nonnegative"); }
        playerIds = ContractIds.players(playerIds);
        stageDefinitionIds = ContractIds.tokens(stageDefinitionIds, "stage definition ID");
    }
}
