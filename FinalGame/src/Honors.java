/** 계정 장식. 닉네임과 태그 원본은 그대로 두고 표시할 때만 칭호를 붙인다. */
record Honors(PlayerOutfit.Mark mark, Title title) {
    static final Honors NONE = new Honors(PlayerOutfit.Mark.NONE, Title.NONE);
    enum Title {
        NONE("없음", null), GRADUATE("졸업생", MatchStore.Goal.FINAL_CLEAR),
        EXPLORER("탐험가", MatchStore.Goal.STAGE_ENTRIES), PARTNER("단짝", MatchStore.Goal.TEAM_KILLS),
        GUIDE("길잡이", MatchStore.Goal.TEAM_ROOMS), HUNTER("사냥꾼", MatchStore.Goal.PERSONAL_KILLS);
        final String label;
        final MatchStore.Goal goal;
        Title(String label, MatchStore.Goal goal) { this.label = label; this.goal = goal; }
        boolean unlocked(MatchStore.Achievements stats) {
            return goal == null || stats != null && goal.count(stats) >= goal.target;
        }
    }
    static int required(PlayerOutfit.Mark mark) { return (Codex.BOOK.size() * mark.percent + 99) / 100; }
    boolean unlocked(Codex book, MatchStore.Achievements stats) {
        return book.found() >= required(mark) && title.unlocked(stats);
    }
    String display(String name) { return title == Title.NONE ? name : "[" + title.label + "] " + name; }
    String encode() { return mark.name() + "." + title.name(); }
    static Honors decode(String data) {
        int dot = data.indexOf('.');
        if (dot < 1) { throw new IllegalArgumentException("Invalid honors"); }
        return new Honors(PlayerOutfit.Mark.valueOf(data.substring(0,dot)), Title.valueOf(data.substring(dot+1)));
    }
}
