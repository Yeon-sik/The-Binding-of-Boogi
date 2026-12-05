/** 계정 장식. 닉네임과 태그 원본은 그대로 두고 표시할 때만 칭호를 붙인다. */
record Honors(PlayerOutfit.Mark mark, Title title) {
    static final Honors NONE = new Honors(PlayerOutfit.Mark.NONE, Title.NONE);
    enum Title {
        NONE("없음", null), GRADUATE("졸업생", MatchStore.Goal.FINAL_CLEAR),
        EXPLORER("탐험가", MatchStore.Goal.STAGE_ENTRIES), PARTNER("단짝", MatchStore.Goal.TEAM_KILLS),
        GUIDE("길잡이", MatchStore.Goal.TEAM_ROOMS), HUNTER("사냥꾼", MatchStore.Goal.PERSONAL_KILLS);
        final String label;
        final MatchStore.Goal goal;
        // 칭호의 표시 이름과 해금 조건을 보관한다.
        Title(String label, MatchStore.Goal goal) { this.label = label; this.goal = goal; }
        // 계정 업적이 칭호 해금 조건을 충족하는지 확인한다.
        boolean unlocked(MatchStore.Achievements stats) {
            return goal == null || stats != null && goal.count(stats) >= goal.target;
        }
    }
    // 표식 해금에 필요한 도감 항목 수를 계산한다.
    static int required(PlayerOutfit.Mark mark) { return (Codex.BOOK.size() * mark.percent + 99) / 100; }
    // 표식과 칭호를 함께 장착할 수 있는지 확인한다.
    boolean unlocked(Codex book, MatchStore.Achievements stats) {
        return book.found() >= required(mark) && title.unlocked(stats);
    }
    // 닉네임에 장착한 칭호를 붙여 표시 이름을 만든다.
    String display(String name) { return title == Title.NONE ? name : "[" + title.label + "] " + name; }
    // 장착 표식과 칭호를 저장용 문자열로 바꾼다.
    String encode() { return mark.name() + "." + title.name(); }
    // 저장된 문자열에서 표식과 칭호를 복원한다.
    static Honors decode(String data) {
        int dot = data.indexOf('.');
        if (dot < 1) { throw new IllegalArgumentException("Invalid honors"); }
        return new Honors(PlayerOutfit.Mark.valueOf(data.substring(0,dot)), Title.valueOf(data.substring(dot+1)));
    }
}
