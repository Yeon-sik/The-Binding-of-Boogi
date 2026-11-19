package networkgame.protocol;

import java.util.Objects;

import networkgame.game.api.ContractIds;
import networkgame.game.api.GameSnapshot;

// 게임 스냅샷에 방·경기 ID, 원장 순번, 최종 해시를 붙여 받는 쪽에서 대조할 수 있게 한다.
/**
 * A가 원장 검증을 마친 뒤 B의 화면에 전달하는 봉투. 생성 자체가 검증은 아니다.
 * 형식만 생성 시 검사한다: 경기 시작 이벤트가 순번 1이므로 공개되는 스냅샷의 sequence는 1 이상이다.
 */
public record VerifiedSnapshot(int schemaVersion, String roomId, String matchId,
        String rulesVersion, long sequence, String headHash, GameSnapshot game) {
    public VerifiedSnapshot {
        if (schemaVersion < 1) { throw new IllegalArgumentException("Schema version must be 1 or greater"); }
        ContractIds.room(roomId);
        ContractIds.uuid(matchId, "match ID");
        ContractIds.token(rulesVersion, "rules version");
        if (sequence < 1) { throw new IllegalArgumentException("Ledger sequence must be 1 or greater"); }
        ContractIds.sha256(headHash, "head hash");
        Objects.requireNonNull(game);
    }
}
