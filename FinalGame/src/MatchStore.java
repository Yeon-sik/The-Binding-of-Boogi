import java.util.List;
import java.util.Map;

/** 방 실행 스레드에서 저장 완료 후에만 경기 결과를 공개한다. */
interface MatchStore {
    void save(VerifiedSnapshot snapshot, List<MatchLedger.Entry> events,
              Map<String, String> accountsByPlayer, List<RewardGrant> rewards);

    enum Item {
        CROWN("costume_crown", 10), HOODIE("costume_mint_hoodie", 10);
        final String id;
        final int price;
        Item(String id, int price) { this.id = id; this.price = price; }
    }
    enum Change { BUY, EQUIP, REMOVE }
    record Wallet(long gold, PlayerOutfit owned, PlayerOutfit equipped) {
        public Wallet {
            if (gold < 0 || equipped.crown() && !owned.crown() || equipped.mintHoodie() && !owned.mintHoodie()) {
                throw new IllegalArgumentException("Invalid wardrobe");
            }
        }
        Wallet(long gold, boolean crown) {
            this(gold, new PlayerOutfit(crown, false), new PlayerOutfit(crown, false));
        }
        boolean owns(Item item) { return item == Item.CROWN ? owned.crown() : owned.mintHoodie(); }
        boolean wears(Item item) { return item == Item.CROWN ? equipped.crown() : equipped.mintHoodie(); }
    }

    record Achievements(long stageEntries, long monsterKills, long finalClears) {
        static final Achievements EMPTY = new Achievements(0, 0, 0);
        public Achievements {
            if (stageEntries < 0 || monsterKills < 0 || finalClears < 0) {
                throw new IllegalArgumentException("Invalid achievement count");
            }
        }
    }

    default Achievements achievements(String account) { return Achievements.EMPTY; }
    Wallet wallet(String account);
    Wallet change(String account, Item item, Change change);

    void abort(String matchId, String reason);

    /** 기존 메모리 전용 테스트와 로컬 모듈 실행용. 운영 서버는 SqliteMatchStore를 전달한다. */
    MatchStore TRANSIENT = new MatchStore() {
        @Override public void save(VerifiedSnapshot snapshot, List<MatchLedger.Entry> events,
                Map<String, String> accountsByPlayer, List<RewardGrant> rewards) { }
        @Override public Wallet wallet(String account) { return new Wallet(0, false); }
        @Override public Wallet change(String account, Item item, Change change) { return wallet(account); }
        @Override public void abort(String matchId, String reason) { }
    };
}
