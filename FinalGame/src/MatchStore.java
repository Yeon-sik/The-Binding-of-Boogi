import java.util.List;
import java.util.Map;
import java.util.Set;

/** 방 실행 스레드에서 저장 완료 후에만 경기 결과를 공개한다. */
interface MatchStore {
    void save(VerifiedSnapshot snapshot, List<MatchLedger.Entry> events,
              Map<String, String> accountsByPlayer, List<RewardGrant> rewards);

    enum Item {
        CROWN("costume_crown", "황금 왕관", Goal.FINAL_CLEAR),
        HOODIE("costume_mint_hoodie", "민트 상의", null),
        GOLDEN_PAPER("costume_golden_paper", "황금 탄환", Goal.STAGE_ENTRIES),
        VIOLET_AURA("costume_violet_aura", "보라 오라", Goal.TEAM_KILLS),
        STAR_STEPS("costume_star_steps", "별빛 발자국", Goal.TEAM_ROOMS),
        // Keep the saved item key so accounts keep both ownership and equipped state.
        BLACK_SHELL("costume_wooden_shell", "검정 등딱지", Goal.PERSONAL_KILLS);

        final String id;
        final String label;
        final Goal goal;
        Item(String id, String label, Goal goal) { this.id = id; this.label = label; this.goal = goal; }

        boolean legacy() { return this == CROWN || this == HOODIE; }

        boolean unlocked(Achievements stats) { return stats != null && (goal == null || goal.count(stats) >= goal.target); }
    }

    enum Change { BUY, EQUIP, REMOVE }

    record Wardrobe(Set<Item> owned, PlayerOutfit equipped) {
        static final Wardrobe EMPTY = new Wardrobe(false);

        public Wardrobe {
            owned = Set.copyOf(owned);
            for (Item item : Item.values()) {
                if (wears(equipped, item) && !owned.contains(item)) { throw new IllegalArgumentException("Invalid wardrobe"); }
            }
        }

        Wardrobe(boolean crown) { this(crown ? Set.of(Item.CROWN) : Set.of(), new PlayerOutfit(crown, false)); }

        boolean owns(Item item) { return owned.contains(item); }
        boolean crownOwned() { return owns(Item.CROWN); }
        boolean mintOwned() { return owns(Item.HOODIE); }
        boolean wears(Item item) { return wears(equipped, item); }
        private static boolean wears(PlayerOutfit outfit, Item item) {
            return switch (item) {
                case CROWN -> outfit.crown();
                case HOODIE -> outfit.mintHoodie();
                case GOLDEN_PAPER -> outfit.rewards().goldenPaper();
                case VIOLET_AURA -> outfit.rewards().violetAura();
                case STAR_STEPS -> outfit.rewards().starSteps();
                case BLACK_SHELL -> outfit.body().shell() == PlayerOutfit.Shell.BLACK;
            };
        }
    }

    enum Goal {
        FINAL_CLEAR("최종 클리어", 1), STAGE_ENTRIES("스테이지 진입", 5),
        TEAM_KILLS("몬스터 처치 · 팀", 10), TEAM_ROOMS("방 이동 · 팀", 15),
        PERSONAL_KILLS("몬스터 처치 · 개인", 25);

        final String label;
        final int target;
        Goal(String label, int target) { this.label = label; this.target = target; }

        long count(Achievements stats) {
            return switch (this) {
                case FINAL_CLEAR -> stats.finalClears();
                case STAGE_ENTRIES -> stats.stageEntries();
                case TEAM_KILLS -> stats.teamKills();
                case TEAM_ROOMS -> stats.teamRoomMoves();
                case PERSONAL_KILLS -> stats.monsterKills();
            };
        }

        boolean team() { return this == TEAM_KILLS || this == TEAM_ROOMS; }

        Item reward() {
            return switch (this) {
                case FINAL_CLEAR -> Item.CROWN;
                case STAGE_ENTRIES -> Item.GOLDEN_PAPER;
                case TEAM_KILLS -> Item.VIOLET_AURA;
                case TEAM_ROOMS -> Item.STAR_STEPS;
                case PERSONAL_KILLS -> Item.BLACK_SHELL;
            };
        }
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

    /** 실제 StageCleared 이벤트 수. 진행 중인 경기도 마지막 저장 시점까지 포함한다. */
    default Honors honors(String account) { return Honors.NONE; }
    default boolean equipHonors(String account, Honors value) { return false; }
    default Codex codex(String account) { return Codex.EMPTY; }

    default long stageClears(String account) { return 0; }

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
