package networkgame.server.persistence;

import java.util.List;
import java.util.Map;

import networkgame.game.api.RewardGrant;
import networkgame.protocol.MatchLedger;
import networkgame.protocol.VerifiedSnapshot;

// 방 서비스가 경기 스냅샷, 이벤트 원장, 획득 보상을 저장하고 경기 중단을 알리는 인터페이스다.
/** 방 실행 스레드에서 저장 완료 후에만 경기 결과를 공개한다. */
public interface MatchStore {
    void save(VerifiedSnapshot snapshot, List<MatchLedger.Entry> events,
              Map<String, String> accountsByPlayer, List<RewardGrant> rewards);

    void abort(String matchId, String reason);

    /** 기존 메모리 전용 테스트와 로컬 모듈 실행용. 운영 서버는 SqliteMatchStore를 전달한다. */
    MatchStore TRANSIENT = new MatchStore() {
        @Override public void save(VerifiedSnapshot snapshot, List<MatchLedger.Entry> events,
                Map<String, String> accountsByPlayer, List<RewardGrant> rewards) { }
        @Override public void abort(String matchId, String reason) { }
    };
}
