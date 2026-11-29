import java.util.List;
import java.util.Map;

/** 방 실행 스레드에서 저장 완료 후에만 경기 결과를 공개한다. */
interface MatchStore {
    void save(VerifiedSnapshot snapshot, List<MatchLedger.Entry> events,
              Map<String, String> accountsByPlayer, List<RewardGrant> rewards);

    enum Item {
        CROWN("costume_crown"), HOODIE("costume_mint_hoodie"), WOODEN_SHELL("costume_wooden_shell");

        final String id;
        Item(String id) { this.id = id; }

        boolean canClaim(Achievements stats) {
            return stats != null && switch (this) {
                case HOODIE -> true;
                case CROWN -> Milestone.FIRST_CLEAR.completed(stats);
                case WOODEN_SHELL -> Milestone.KILLS_25.completed(stats);
            };
        }
    }

    enum Change { BUY, EQUIP, REMOVE }

    record Wardrobe(PlayerOutfit owned, PlayerOutfit equipped) {
        static final Wardrobe EMPTY = new Wardrobe(false);

        public Wardrobe {
            if (equipped.crown() && !owned.crown() || equipped.mintHoodie() && !owned.mintHoodie()
                    || equipped.woodenShell() && !owned.woodenShell()) {
                throw new IllegalArgumentException("Invalid wardrobe");
            }
        }

        Wardrobe(boolean crown) {
            this(new PlayerOutfit(crown, false), new PlayerOutfit(crown, false));
        }

        boolean owns(Item item) { return has(owned, item); }
        boolean wears(Item item) { return has(equipped, item); }

        private static boolean has(PlayerOutfit outfit, Item item) {
            return switch (item) {
                case CROWN -> outfit.crown();
                case HOODIE -> outfit.mintHoodie();
                case WOODEN_SHELL -> outfit.woodenShell();
            };
        }
    }

    enum Milestone {
        FIRST_STAGE("첫 스테이지", 1, Achievements::stageEntries, ""),
        STAGES_10("스테이지 진입", 10, Achievements::stageEntries, ""),
        KILLS_10("몬스터 처치", 10, Achievements::monsterKills, ""),
        KILLS_25("몬스터 처치", 25, Achievements::monsterKills, "나무 등딱지"),
        FIRST_CLEAR("최종 클리어", 1, Achievements::finalClears, "황금 왕관");

        final String label;
        final int goal;
        final String reward;
        private final java.util.function.ToLongFunction<Achievements> count;

        Milestone(String label, int goal, java.util.function.ToLongFunction<Achievements> count, String reward) {
            this.label = label;
            this.goal = goal;
            this.count = count;
            this.reward = reward;
        }

        long progress(Achievements stats) { return Math.min(goal, count.applyAsLong(stats)); }
        boolean completed(Achievements stats) { return progress(stats) == goal; }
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
