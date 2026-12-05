import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** 도감 설명과 그림은 설치 파일에만 두고, 서버는 계정별 집계만 보낸다. */
record Codex(Map<String, Count> entries) {
    enum Page { MONSTER, BOSS, ITEM }
    record Entry(String id, Page page, String name, String detail, String pattern, String note) { }
    record Count(long total, long flawless) {
        // 발견 횟수와 무피격 횟수가 가능한 범위인지 확인한다.
        Count {
            if (total < 1 || flawless < 0 || flawless > total) { throw new IllegalArgumentException("Invalid discovery"); }
        }
    }

    static final List<Entry> BOOK = buildBook();
    // 몬스터, 보스, 아이템의 전체 도감 항목을 만든다.
    private static List<Entry> buildBook() {
        var entries = new java.util.ArrayList<>(List.of(
        monster("cat", "한성냥이", "추적 · 원거리", "가까이 다가오면 멈춰 침을 뱉는다.", "공격 방향이 정해지면 옆으로 피하자."),
        monster("chicken", "흰 닭", "배회 · 접촉", "방 안을 돌아다니며 방향을 바꾼다.", "좁은 통로에서 마주치지 않도록 하자."),
        monster("sangchi", "상찌", "직선 돌진", "같은 줄의 상대를 향해 돌진한다.", "가로와 세로로 나란히 서지 말자."),
        new Entry("vscode", Page.BOSS, "VS Code", "체력 " + MvpVscodeBossAttack.MAX_HP + "   /   1층",
                "오류탄 세 발과 근접 공격을 섞는다.", "바닥 예고를 보고 내려찍기와 휘두르기를 피하자."),
        new Entry("claude", Page.BOSS, "Claude", "체력 " + MvpClaudeBossAttack.MAX_HP + "   /   2층",
                "탄막과 광선, 내려찍기를 사용한다.", "체력이 절반으로 줄면 두 번째 단계에 들어간다.")
        ));
        for (var item : MvpItemCatalog.all()) {
            entries.add(new Entry(item.id, Page.ITEM, item.name, item.grade(), item.description, "몬스터 드롭 · 가까이에서 E로 획득"));
        }
        return List.copyOf(entries);
    }

    // 몬스터의 공격 방식과 설명을 담은 도감 항목을 만든다.
    private static Entry monster(String id, String name, String attack, String pattern, String note) {
        return new Entry(id, Page.MONSTER, name, "체력 " + MvpGameRules.MONSTER_HP + "   /   " + attack, pattern, note);
    }

    // 발견 기록을 수정할 수 없는 맵으로 보관한다.
    Codex { entries = Map.copyOf(entries); }
    static final Codex EMPTY = new Codex(Map.of());
    // 도감에서 발견한 항목 수를 센다.
    int found() { return (int) BOOK.stream().filter(e -> entries.containsKey(e.id())).count(); }
    // 발견 기록을 ID 순서로 정렬해 전송 문자열로 바꾼다.
    String encode() {
        return new TreeMap<>(entries).entrySet().stream().map(e -> e.getKey() + ":" + e.getValue().total()
                + ":" + e.getValue().flawless()).collect(Collectors.joining(","));
    }
    // 수신 문자열에서 도감 항목별 발견 횟수를 복원한다.
    static Codex decode(String data) {
        var entries = new TreeMap<String, Count>();
        if (!data.isEmpty()) {
            for (String row : data.split(",", -1)) {
                String[] fields = row.split(":", -1);
                RoomCodec.requireLength(fields, 3);
                ContractIds.token(fields[0], "codex id");
                if (entries.put(fields[0], new Count(Long.parseLong(fields[1]), Long.parseLong(fields[2]))) != null) {
                    throw new IllegalArgumentException("Duplicate discovery");
                }
            }
        }
        return new Codex(entries);
    }
}
