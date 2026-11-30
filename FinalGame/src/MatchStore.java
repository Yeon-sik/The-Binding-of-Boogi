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

    enum Goal {
        FINAL_CLEAR("최종 클리어", 1), STAGE_ENTRIES("스테이지 진입", 5),
        TEAM_KILLS("몬스터 처치 · 팀", 10), TEAM_ROOMS("방 이동 · 팀", 15);

        final String label;
        final int target;
        Goal(String label, int target) { this.label = label; this.target = target; }

        long count(Achievements stats) {
            return switch (this) {
                case FINAL_CLEAR -> stats.finalClears();
                case STAGE_ENTRIES -> stats.stageEntries();
                case TEAM_KILLS -> stats.teamKills();
                case TEAM_ROOMS -> stats.teamRoomMoves();
            };
        }

        boolean team() { return this == TEAM_KILLS || this == TEAM_ROOMS; }
    }

    record Achievements(long stageEntries, long monsterKills, long finalClears, long teamKills, long teamRoomMoves) {
        static final Achievements EMPTY = new Achievements(0, 0, 0);

        Achievements(long stageEntries, long monsterKills, long finalClears) {
            this(stageEntries, monsterKills, finalClears, 0, 0);
        }

        public Achievements {
            if (stageEntries < 0 || monsterKills < 0 || finalClears < 0 || teamKills < 0 || teamRoomMoves < 0) {
                throw new IllegalArgumentException("Invalid achievement count");
            }
        }
    }

    default Achievements achievements(String account) { return Achievements.EMPTY; }
    Wardrobe wardrobe(String account);
    Wardrobe change(String account, Item item, Change change);
    default Wardrobe selectStyle(String account, PlayerOutfit.Body body) { return wardrobe(account); }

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
