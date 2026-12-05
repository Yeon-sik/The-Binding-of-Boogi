import java.util.List;
import java.util.Map;
import java.util.Set;

/** 방 실행 스레드에서 저장 완료 후에만 경기 결과를 공개한다. */
interface MatchStore {
    // 경기 스냅샷과 원장, 계정 명단, 보상을 저장한다.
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
        // 외형 아이템의 ID, 표시 이름, 해금 조건을 보관한다.
        Item(String id, String label, Goal goal) { this.id = id; this.label = label; this.goal = goal; }

        // 이전 클라이언트에서도 인식하는 외형 아이템인지 확인한다.
        boolean legacy() { return this == CROWN || this == HOODIE; }

        // 계정 업적이 외형 아이템의 해금 조건을 채웠는지 확인한다.
        boolean unlocked(Achievements stats) { return stats != null && (goal == null || goal.count(stats) >= goal.target); }
    }

    enum Change { BUY, EQUIP, REMOVE }

    record Wardrobe(Set<Item> owned, PlayerOutfit equipped) {
        static final Wardrobe EMPTY = new Wardrobe(false);

        // 보유 아이템을 복사하고 장착 중인 아이템이 보유 목록에 있는지 확인한다.
        public Wardrobe {
            owned = Set.copyOf(owned);
            for (Item item : Item.values()) {
                if (wears(equipped, item) && !owned.contains(item)) { throw new IllegalArgumentException("Invalid wardrobe"); }
            }
        }

        // 왕관 보유 여부로 기본 옷장을 만든다.
        Wardrobe(boolean crown) { this(crown ? Set.of(Item.CROWN) : Set.of(), new PlayerOutfit(crown, false)); }

        // 옷장에 지정한 아이템이 있는지 확인한다.
        boolean owns(Item item) { return owned.contains(item); }
        // 왕관을 보유하고 있는지 확인한다.
        boolean crownOwned() { return owns(Item.CROWN); }
        // 민트 후드를 보유하고 있는지 확인한다.
        boolean mintOwned() { return owns(Item.HOODIE); }
        // 현재 외형에 지정한 아이템을 장착했는지 확인한다.
        boolean wears(Item item) { return wears(equipped, item); }
        // 외형 데이터에서 아이템별 장착 여부를 찾는다.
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
        // 업적 목표의 표시 문구와 필요한 횟수를 보관한다.
        Goal(String label, int target) { this.label = label; this.target = target; }

        // 계정 업적에서 현재 목표에 해당하는 진행 횟수를 가져온다.
        long count(Achievements stats) {
            return switch (this) {
                case FINAL_CLEAR -> stats.finalClears();
                case STAGE_ENTRIES -> stats.stageEntries();
                case TEAM_KILLS -> stats.teamKills();
                case TEAM_ROOMS -> stats.teamRoomMoves();
                case PERSONAL_KILLS -> stats.monsterKills();
            };
        }

        // 팀 기록을 기준으로 하는 업적 목표인지 확인한다.
        boolean team() { return this == TEAM_KILLS || this == TEAM_ROOMS; }

        // 업적 목표를 달성했을 때 해금할 외형 아이템을 반환한다.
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

        // 팀 기록이 0인 업적 스냅샷을 만든다.
        Achievements(long stageEntries, long monsterKills, long finalClears) {
            this(stageEntries, monsterKills, finalClears, 0, 0);
        }

        // 업적 기록에 음수인 횟수가 있는지 검사한다.
        public Achievements {
            if (stageEntries < 0 || monsterKills < 0 || finalClears < 0 || teamKills < 0 || teamRoomMoves < 0) {
                throw new IllegalArgumentException("Invalid achievement count");
            }
        }
    }

    /** 실제 StageCleared 이벤트 수. 진행 중인 경기도 마지막 저장 시점까지 포함한다. */
    default Honors honors(String account) { return Honors.NONE; }
    // 계정의 표식과 칭호 장착을 요청한다.
    default boolean equipHonors(String account, Honors value) { return false; }
    // 계정의 도감 발견 기록을 반환한다.
    default Codex codex(String account) { return Codex.EMPTY; }

    // 계정의 누적 스테이지 완료 횟수를 반환한다.
    default long stageClears(String account) { return 0; }

    // 계정의 업적 진행 기록을 반환한다.
    default Achievements achievements(String account) { return Achievements.EMPTY; }
    // 계정의 보유 외형과 장착 상태를 조회한다.
    Wardrobe wardrobe(String account);
    // 외형 아이템의 장착 상태 변경을 요청한다.
    Wardrobe change(String account, Item item, Change change);
    // 선택한 후드와 등껍질을 계정의 외형에 반영한다.
    default Wardrobe selectStyle(String account, PlayerOutfit.Body body) { return wardrobe(account); }

    // 진행 중인 경기를 중단으로 정산한다.
    void abort(String matchId, String reason);

    /** 기존 메모리 전용 테스트와 로컬 모듈 실행용. 운영 서버는 SqliteMatchStore를 전달한다. */
    MatchStore TRANSIENT = new MatchStore() {
        // 저장하지 않는 구현에서 경기 저장 요청을 받는다.
        @Override public void save(VerifiedSnapshot snapshot, List<MatchLedger.Entry> events,
                Map<String, String> accountsByPlayer, List<RewardGrant> rewards) { }
        // 저장하지 않는 구현의 빈 옷장을 반환한다.
        @Override public Wardrobe wardrobe(String account) { return Wardrobe.EMPTY; }
        // 저장하지 않는 구현의 현재 옷장을 반환한다.
        @Override public Wardrobe change(String account, Item item, Change change) { return wardrobe(account); }
        // 저장하지 않는 구현에서 경기 중단 요청을 받는다.
        @Override public void abort(String matchId, String reason) { }
    };
}
