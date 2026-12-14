import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;

/** 획득 전 받침대, 배경 없는 보유 아이템 칸과 하단 능력치. */
final class MvpItemArt {
    private static final int COLUMNS = 3, ROWS = 3, SLOT_SIZE = 39, SLOT_STEP = 43;
    static final int INVENTORY_WIDTH = (COLUMNS - 1) * SLOT_STEP + SLOT_SIZE;
    static final int INVENTORY_HEIGHT = (ROWS - 1) * SLOT_STEP + SLOT_SIZE;
    private static final int GRID_LEFT = 0, GRID_TOP = 0;

    private MvpItemArt() { }

    // 플레이어가 보유한 아이템을 도감 순서대로 모은다.
    private static java.util.List<MvpItemCatalog.Item> owned(GameSnapshot.Player player) {
        return MvpItemCatalog.all().stream().filter(item -> player.items().contains(item.id)).limit(COLUMNS * ROWS).toList();
    }

    // 빈 줄을 제외하고 실제 보유 칸이 차지하는 높이를 구한다.
    static int inventoryHeight(GameSnapshot.Player player) {
        int count = player == null ? 0 : owned(player).size();
        return count == 0 ? 0 : ((count - 1) / COLUMNS) * SLOT_STEP + SLOT_SIZE;
    }

    // 인벤토리 안의 좌표가 가리키는 아이템을 반환한다.
    static MvpItemCatalog.Item inventoryItemAt(GameSnapshot.Player player, double x, double y) {
        if (player == null || x < GRID_LEFT || y < GRID_TOP || y >= INVENTORY_HEIGHT) { return null; }
        int column = (int) ((x - GRID_LEFT) / SLOT_STEP), row = (int) ((y - GRID_TOP) / SLOT_STEP);
        if (column >= COLUMNS || (x - GRID_LEFT) % SLOT_STEP >= SLOT_SIZE
                || (y - GRID_TOP) % SLOT_STEP >= SLOT_SIZE) { return null; }
        int index = row * COLUMNS + column;
        var items = owned(player);
        return index >= items.size() ? null : items.get(index);
    }

    // 현재 플레이어가 볼 수 있는 방 아이템과 그 가격을 그린다.
    static void offers(Graphics2D graphics, MvpSprites sprites, GameSnapshot game, String self, MvpRoomGrid.Size room) {
        var local = game.players().stream().filter(player -> player.playerId().equals(self)).findFirst().orElse(null);
        GameSnapshot.ItemOffer focused = null;
        double closest = 73;
        for (var offer : game.itemOffers()) {
            boolean available = offer.availableTo(self);
            double distance = local == null ? Double.POSITIVE_INFINITY
                    : Math.hypot(offer.x() - local.x() - 14, offer.y() - local.y() - 14);
            if (available && distance < closest) { focused = offer; closest = distance; }
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                if (!available) { g.setComposite(AlphaComposite.SrcOver.derive(0.45f)); }
                g.setColor(new Color(18, 16, 23, 150)); g.fillOval(offer.x() - 29, offer.y() + 10, 58, 20);
                g.setColor(new Color(91, 78, 87)); g.fillRect(offer.x() - 25, offer.y() + 8, 50, 13);
                g.setColor(new Color(145, 123, 126)); g.fillRect(offer.x() - 25, offer.y() + 8, 50, 4);
                var icon = sprites.item(offer.itemId());
                if (icon != null) { g.drawImage(icon, offer.x() - 32, offer.y() - 48, 64, 64, null); }
                var item = MvpItemCatalog.find(offer.itemId());
                g.setFont(sprites.font(10)); g.setColor(new Color(244, 230, 206));
                center(g, item.name, offer.x(), offer.y() + 37);
                g.setFont(sprites.font(9)); g.setColor(available ? new Color(246, 197, 105) : new Color(177, 168, 172));
                String label = offer.ownerPlayerId() != null ? available ? "내 보상 · E 선택" : "동료 보상"
                        : offer.drop() ? item.grade() + " · E 줍기" : offer.price() + " G · E 구매";
                center(g, label, offer.x(), offer.y() + 51);
            } finally { g.dispose(); }
        }
        if (focused != null) {
            graphics.setColor(new Color(248, 198, 102));
            graphics.drawOval(focused.x() - 34, focused.y() + 3, 68, 25);
        }
    }

    // 플레이어 인벤토리의 칸과 보유 아이템 그림을 그린다.
    static void inventory(Graphics2D graphics, MvpSprites sprites, GameSnapshot.Player player) {
        if (player == null) { return; }
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            var items = owned(player);
            g.clipRect(0, 0, INVENTORY_WIDTH, INVENTORY_HEIGHT);
            for (int i = 0; i < items.size(); i++) {
                int x = GRID_LEFT + i % COLUMNS * SLOT_STEP, y = GRID_TOP + i / COLUMNS * SLOT_STEP;
                var slot = sprites.hudArt().itemSlot(true);
                if (slot != null) { g.drawImage(slot, x, y, null); }
                var icon = sprites.item(items.get(i).id);
                if (icon != null) { g.drawImage(icon, x + 3, y + 3, null); }
            }
        } finally { g.dispose(); }
    }

    // 능력치는 패널 없이 화면 맨 아래 한 줄에 표시한다. 원점은 글자의 기준선이다.
    static void statistics(Graphics2D graphics, MvpSprites sprites, GameSnapshot.Player player, int width) {
        if (player == null) { return; }
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            var stats = MvpItemCatalog.stats(player.items());
            g.setFont(sprites.font(9));
            String[] values = {
                "공격 " + stats.damage(), "치명타 " + stats.critChance() + "%",
                "공격 속도 %.2f배".formatted(stats.attackRate()),
                "이동 속도 %.2f배".formatted(stats.moveSpeed() / MvpGameRules.MOVE_SPEED),
                "사거리 " + (int) stats.range(), "보호막 " + player.shield()
            };
            int step = width / values.length;
            for (int i = 0; i < values.length; i++) {
                g.setColor(new Color(20, 17, 25, 220)); g.drawString(values[i], i * step + 1, 1);
                g.setColor(new Color(217, 208, 192)); g.drawString(values[i], i * step, 0);
            }
        } finally { g.dispose(); }
    }

    // 아이템 문구를 지정한 가로 중심에 맞춰 그린다.
    private static void center(Graphics2D g, String text, int x, int y) {
        g.drawString(text, x - g.getFontMetrics().stringWidth(text) / 2, y);
    }
}
