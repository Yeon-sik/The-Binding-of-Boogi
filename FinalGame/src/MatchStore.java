import java.util.List;
import java.util.Map;

/** 방 실행 스레드에서 저장 완료 후에만 경기 결과를 공개한다. */
interface MatchStore {
    void save(VerifiedSnapshot snapshot, List<MatchLedger.Entry> events,
              Map<String, String> accountsByPlayer, List<RewardGrant> rewards);

    String CROWN_ITEM = "costume_crown";
    int CROWN_PRICE = 10;
    record Wallet(long gold, boolean crown) {
        public Wallet { if (gold < 0) { throw new IllegalArgumentException("Negative gold"); } }
    }

    Wallet wallet(String account);
    Wallet buyCrown(String account);

    void abort(String matchId, String reason);

    /** 기존 메모리 전용 테스트와 로컬 모듈 실행용. 운영 서버는 SqliteMatchStore를 전달한다. */
    MatchStore TRANSIENT = new MatchStore() {
        @Override public void save(VerifiedSnapshot snapshot, List<MatchLedger.Entry> events,
                Map<String, String> accountsByPlayer, List<RewardGrant> rewards) { }
        @Override public Wallet wallet(String account) { return new Wallet(0, false); }
        @Override public Wallet buyCrown(String account) { return wallet(account); }
        @Override public void abort(String matchId, String reason) { }
    };
}
