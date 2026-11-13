import java.util.List;
import java.util.Map;

/** 방 실행 스레드에서 저장 완료 후에만 경기 결과를 공개한다. */
interface MatchStore {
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
