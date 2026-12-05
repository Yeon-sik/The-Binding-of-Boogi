import java.util.Comparator;
import java.util.List;
import java.util.Random;

/** 처치 순서 외의 난수 소비나 방 재방문이 드롭을 바꾸지 않도록 개별 시드를 쓴다. */
final class MvpLoot {
    private MvpLoot() { }

    // 경기 시드와 후보 가중치로 몬스터 아이템 드롭을 뽑는다.
    static MvpItemCatalog.Item roll(long seed, boolean boss, List<MvpItemCatalog.Item> eligible) {
        Random random = new Random(seed);
        if (eligible.isEmpty() || !boss && random.nextInt(100) >= 5) { return null; }
        int ticket = random.nextInt(eligible.stream().mapToInt(MvpItemCatalog.Item::weight).sum());
        for (var item : eligible) {
            ticket -= item.weight();
            if (ticket < 0) { return item; }
        }
        throw new AssertionError("Invalid drop weights");
    }

    // 계단과 벽을 피해 실제로 설 수 있는 가장 가까운 칸을 고른다.
    static MvpRoomGrid.Tile position(MvpRoomTemplate template, boolean boss, double x, double y,
            List<GameSnapshot.ItemOffer> offers) {
        var tiles = new java.util.ArrayList<MvpRoomGrid.Tile>();
        var room = MvpRoomGrid.DUNGEON;
        for (int row = 1; row < MvpRoomGrid.ROWS - 1; row++) {
            for (int col = 1; col < MvpRoomGrid.COLUMNS - 1; col++) {
                var tile = new MvpRoomGrid.Tile(col, row);
                if (!template.playerAccessible(tile)) { continue; }
                int half = MvpGameRules.PLAYER_SIZE / 2;
                if (template.blocksMovement(tile.centerX()-half, tile.centerY()-half, 2*half)) { continue; }
                if (boss && Math.hypot(tile.centerX()-MvpStageExit.centerX(room), tile.centerY()-MvpStageExit.centerY(room)) < 132) { continue; }
                tiles.add(tile);
            }
        }
        return tiles.stream().min(Comparator.<MvpRoomGrid.Tile>comparingLong(t -> offers.stream()
                .filter(o -> Math.hypot(t.centerX()-o.x(), t.centerY()-o.y()) < 108).count())
                .thenComparingDouble(t -> Math.hypot(t.centerX()-x, t.centerY()-y))).orElseThrow();
    }
}
