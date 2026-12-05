import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** 경기 중에만 유지하는 개인 아이템. 계정 재산이나 데이터베이스와 분리한다. */
final class MvpRunItems {
    private final Set<String> owned = new TreeSet<>();
    private final Set<String> acquired = new HashSet<>();
    private MvpItemCatalog.Stats stats = MvpItemCatalog.stats(List.of());
    private int shield;
    private int prescriptionUses;

    // 이미 획득한 아이템인지 확인해 다시 주울 수 있는지 판단한다.
    boolean canAcquire(MvpItemCatalog.Item item) {
        return item == MvpItemCatalog.Item.STALE_LUNCH || !acquired.contains(item.id);
    }

    // 아이템을 획득 목록에 반영하고 장착 효과를 갱신한다.
    void acquire(MvpItemCatalog.Item item) {
        if (!canAcquire(item)) { throw new IllegalStateException("Item already acquired"); }
        acquired.add(item.id);
        if (item != MvpItemCatalog.Item.STALE_LUNCH) { owned.add(item.id); }
        if (item == MvpItemCatalog.Item.LAST_BANDAGE) { shield = 1; }
        if (item == MvpItemCatalog.Item.PRESCRIPTION) { prescriptionUses = 3; }
        stats = MvpItemCatalog.stats(owned);
    }

    // 현재 보유 아이템이 반영된 전투 능력치를 반환한다.
    MvpItemCatalog.Stats stats() { return stats; }
    // 현재 보유 아이템 ID의 읽기 전용 목록을 반환한다.
    List<String> owned() { return List.copyOf(owned); }
    // 현재 보호막이 막을 수 있는 남은 횟수를 반환한다.
    int shield() { return shield; }

    // 보호막이 있으면 한 회 소모하고 피해를 막는다.
    boolean blockDamage() {
        if (shield == 0) { return false; }
        shield--; return true;
    }

    // 되돌리기 아이템을 소모해 부활할 수 있는지 확인한다.
    boolean revive() {
        if (!owned.remove(MvpItemCatalog.Item.UNDO_KEY.id)) { return false; }
        stats = MvpItemCatalog.stats(owned);
        return true;
    }

    // 새 스테이지에서 처방전 아이템의 사용 횟수를 다시 정한다.
    void beginStage() { prescriptionUses = owned.contains(MvpItemCatalog.Item.PRESCRIPTION.id) ? 3 : 0; }

    // 전투방을 정리했을 때 처방전 사용 횟수를 차감하고 회복량을 반환한다.
    int roomHeal() {
        if (prescriptionUses == 0) { return 0; }
        prescriptionUses--; return MvpItemCatalog.HEALTH_CELL;
    }
}
