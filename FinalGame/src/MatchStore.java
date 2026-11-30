import java.util.List;
import java.util.Map;

/** 방 실행 스레드에서 저장 완료 후에만 경기 결과를 공개한다. */
interface MatchStore {
    void save(VerifiedSnapshot snapshot, List<MatchLedger.Entry> events,
              Map<String, String> accountsByPlayer, List<RewardGrant> rewards);

    enum Item {
        CROWN("costume_crown"), HOODIE("costume_mint_hoodie");

        final String id;
        Item(String id) { this.id = id; }
    }

    enum Change { BUY, EQUIP, REMOVE }

    record Wardrobe(boolean crownOwned, boolean mintOwned, PlayerOutfit equipped) {
        static final Wardrobe EMPTY = new Wardrobe(false);

        public Wardrobe {
            if (equipped.crown() && !crownOwned || equipped.mintHoodie() && !mintOwned) {
                throw new IllegalArgumentException("Invalid wardrobe");
            }
        }

        Wardrobe(boolean crown) { this(crown, false, new PlayerOutfit(crown, false)); }

        boolean owns(Item item) { return item == Item.CROWN ? crownOwned : mintOwned; }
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
    Wardrobe wardrobe(String account);
    Wardrobe change(String account, Item item, Change change);
    default Wardrobe selectStyle(String account, PlayerOutfit.Hoodie hoodie) { return wardrobe(account); }

    void abort(String matchId, String reason);

    /** 기존 메모리 전용 테스트와 로컬 모듈 실행용. 운영 서버는 SqliteMatchStore를 전달한다. */
    MatchStore TRANSIENT = new MatchStore() {
        @Override public void save(VerifiedSnapshot snapshot, List<MatchLedger.Entry> events,
                Map<String, String> accountsByPlayer, List<RewardGrant> rewards) { }
        @Override public Wardrobe wardrobe(String account) { return Wardrobe.EMPTY; }
        @Override public Wardrobe change(String account, Item item, Change change) { return wardrobe(account); }
        @Override public void abort(String matchId, String reason) { }
    };
}
