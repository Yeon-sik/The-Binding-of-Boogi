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

    boolean canAcquire(MvpItemCatalog.Item item) {
        return item == MvpItemCatalog.Item.STALE_LUNCH || !acquired.contains(item.id);
    }

    void acquire(MvpItemCatalog.Item item) {
        if (!canAcquire(item)) { throw new IllegalStateException("Item already acquired"); }
        acquired.add(item.id);
        if (item != MvpItemCatalog.Item.STALE_LUNCH) { owned.add(item.id); }
        if (item == MvpItemCatalog.Item.LAST_BANDAGE) { shield = 1; }
        if (item == MvpItemCatalog.Item.PRESCRIPTION) { prescriptionUses = 3; }
        stats = MvpItemCatalog.stats(owned);
    }

    MvpItemCatalog.Stats stats() { return stats; }
    List<String> owned() { return List.copyOf(owned); }
    int shield() { return shield; }

    boolean blockDamage() {
        if (shield == 0) { return false; }
        shield--; return true;
    }

    boolean revive() {
        if (!owned.remove(MvpItemCatalog.Item.UNDO_KEY.id)) { return false; }
        stats = MvpItemCatalog.stats(owned);
        return true;
    }

    void beginStage() { prescriptionUses = owned.contains(MvpItemCatalog.Item.PRESCRIPTION.id) ? 3 : 0; }

    int roomHeal() {
        if (prescriptionUses == 0) { return 0; }
        prescriptionUses--; return MvpItemCatalog.HEALTH_CELL;
    }
}
