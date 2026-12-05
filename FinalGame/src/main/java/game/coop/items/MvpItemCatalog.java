import java.util.Collection;
import java.util.List;

/** 팀 아이템 기획안의 20종. 서버 효과와 화면 설명이 같은 정의를 사용한다. */
final class MvpItemCatalog {
    static final int HEALTH_CELL = MvpGameRules.HEALTH_PER_SHELL;
    static final int BASE_RANGE = 520;

    enum Item {
        STALE_LUNCH("stale-lunch", "식어버린 도시락", "체력 2칸 회복", 10),
        ATTENDANCE_SLIP("attendance-slip", "구겨진 출석 인정서", "최대 체력 +1칸", 20),
        WORN_JACKET("worn-jacket", "해진 과잠", "최대 체력 +1칸, 이동 속도 -5%", 20),
        LAST_BANDAGE("last-bandage", "마지막 반창고", "체력 1칸 회복, 다음 피해 1회 방어", 15),
        PRESCRIPTION("prescription", "보건실 처방전", "전투방 클리어 시 체력 1칸 회복 · 층마다 3회", 20),
        RED_PEN("red-pen", "말라붙은 빨간 펜", "공격력 +20%", 20),
        TORN_TEXTBOOK("torn-textbook", "찢어진 전공서", "공격력 +30%, 공격 속도 -10%", 20),
        LATE_COFFEE("late-coffee", "새벽 세 시의 커피", "공격 속도 +20%", 20),
        BROKEN_CLOCK("broken-clock", "깨진 알람시계", "공격 속도 +30%, 최대 체력 -1칸", 20),
        WORN_SNEAKERS("worn-sneakers", "닳아버린 운동화", "이동 속도 +15%", 15),
        STAIRWELL_KEY("stairwell-key", "비상계단 열쇠", "이동 속도 +10%, 사거리 +15%", 20),
        SYLLABUS("syllabus", "끝없는 강의계획서", "사거리 +30%", 15),
        BENT_RULER("bent-ruler", "휘어진 자", "탄속 +25%, 사거리 +15%", 15),
        FAILED_ANSWER("failed-answer", "실패한 모범답안", "치명타 확률 +10% · 피해 2배", 20),
        SCHOLARSHIP("scholarship", "찢긴 장학 증서", "공격력·공격 속도·이동 속도 +8%", 25),
        PHOTOCOPIER("photocopier", "고장 난 복사기", "2발을 나란히 발사 · 각각 공격력의 65%", 25),
        STAPLER("stapler", "녹슨 스테이플러", "적 1명 추가 관통", 25),
        PAPER_PLANE("paper-plane", "반송된 종이비행기", "되돌아오는 종이 · 귀환 피해 50%", 25),
        NAMELESS_TEAMMATE("nameless-teammate", "이름 없는 팀원", "그림자 동료가 2초마다 공격 · 공격력의 40%", 25),
        UNDO_KEY("undo-key", "제출 취소 버튼", "사망 시 1회 체력 2칸으로 부활 · 현재 전투방 초기화", 30);

        final String id;
        final String name;
        final String description;
        final int price;

        // 아이템의 ID, 이름, 설명과 가격을 보관한다.
        Item(String id, String name, String description, int price) {
            this.id = id; this.name = name; this.description = description; this.price = price;
        }

        // 가격대에 해당하는 아이템 등급을 반환한다.
        String grade() { return price >= 30 ? "전설" : price >= 25 ? "영웅" : price >= 20 ? "희귀" : "일반"; }
        // 아이템 등급에 따른 무작위 선택 가중치를 반환한다.
        int weight() { return price >= 30 ? 1 : price >= 25 ? 2 : price >= 20 ? 4 : 6; }

        // 황금방에서 우선 제안하고 상점에서는 제외하는 특수 아이템인지 확인한다.
        boolean special() { return ordinal() >= PHOTOCOPIER.ordinal(); }
        // 아이템의 번호와 ID로 스프라이트 경로를 만든다.
        String assetPath() { return "sprites/pixel-grid-v2/items/%02d-%s.png".formatted(ordinal() + 1, id); }
    }

    record Stats(int maxHp, int damage, double attackRate, double moveSpeed,
            double range, double shotSpeed, int critChance, boolean doubleShot,
            boolean piercing, boolean returning, boolean companion) { }

    private MvpItemCatalog() { }

    // ID에 해당하는 카탈로그 아이템을 찾는다.
    static Item find(String id) {
        for (var item : Item.values()) { if (item.id.equals(id)) { return item; } }
        throw new IllegalArgumentException("Unknown run item: " + id);
    }

    // 보유 아이템의 효과를 합산해 현재 전투 능력치를 계산한다.
    static Stats stats(Collection<String> ids) {
        int health = MvpGameRules.PLAYER_HP, damage = 100, rate = 100, move = 100, range = 100, speed = 100, crit = 0;
        for (String id : ids) {
            switch (find(id)) {
                case ATTENDANCE_SLIP -> health += HEALTH_CELL;
                case WORN_JACKET -> { health += HEALTH_CELL; move -= 5; }
                case RED_PEN -> damage += 20;
                case TORN_TEXTBOOK -> { damage += 30; rate -= 10; }
                case LATE_COFFEE -> rate += 20;
                case BROKEN_CLOCK -> { rate += 30; health -= HEALTH_CELL; }
                case WORN_SNEAKERS -> move += 15;
                case STAIRWELL_KEY -> { move += 10; range += 15; }
                case SYLLABUS -> range += 30;
                case BENT_RULER -> { speed += 25; range += 15; }
                case FAILED_ANSWER -> crit += 10;
                case SCHOLARSHIP -> { damage += 8; rate += 8; move += 8; }
                default -> { }
            }
        }
        return new Stats(Math.max(HEALTH_CELL, health), Math.max(1, Math.round(MvpGameRules.SHOT_DAMAGE * damage / 100f)),
                Math.clamp(rate / 100.0, 0.5, 2.0), MvpGameRules.MOVE_SPEED * Math.clamp(move / 100.0, 0.5, 1.5),
                Math.min(900, BASE_RANGE * range / 100.0), MvpGameRules.BULLET_SPEED * Math.min(2, speed / 100.0),
                Math.min(50, crit), ids.contains(Item.PHOTOCOPIER.id), ids.contains(Item.STAPLER.id),
                ids.contains(Item.PAPER_PLANE.id), ids.contains(Item.NAMELESS_TEAMMATE.id));
    }

    // 카탈로그에 있는 모든 아이템을 반환한다.
    static List<Item> all() { return List.of(Item.values()); }
}
