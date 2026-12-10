import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;

/** 획득 전 받침대와 채팅 아래의 가로형 개인 보유 아이템. */
final class MvpItemArt {
    static final int INVENTORY_WIDTH = 900;
    private static final int COLUMNS = 20, SLOT_SIZE = 39, SLOT_STEP = 43;
    private static final int GRID_LEFT = 9, GRID_TOP = 23;

    private MvpItemArt() { }

    // 플레이어가 보유한 아이템을 도감 순서대로 모은다.
    private static java.util.List<MvpItemCatalog.Item> owned(GameSnapshot.Player player) {
        return MvpItemCatalog.all().stream().filter(item -> player.items().contains(item.id)).toList();
    }

    // 보유 아이템 수로 인벤토리 패널 높이를 구한다.
    static int inventoryHeight(GameSnapshot.Player player) {
        int count = player == null ? 0 : player.items().size();
        return GRID_TOP + Math.max(1, (count + COLUMNS - 1) / COLUMNS) * SLOT_STEP + 30;
    }

    // 인벤토리 안의 좌표가 가리키는 아이템을 반환한다.
    static MvpItemCatalog.Item inventoryItemAt(GameSnapshot.Player player, double x, double y) {
        if (player == null || x < GRID_LEFT || y < GRID_TOP) { return null; }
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
            var item = MvpItemCatalog.find(focused.itemId());
            graphics.setColor(new Color(248, 198, 102));
            graphics.drawOval(focused.x() - 34, focused.y() + 3, 68, 25);
            // 방 이름과 계단 안내가 차지하는 하단 한 줄을 비워 둔다.
            int bottom = room.height() - 28;
            graphics.drawImage(sprites.hudArt().itemDescription(room.width() - 64), 32, bottom - 61, null);
            graphics.setFont(sprites.font(12)); graphics.setColor(new Color(248, 220, 172));
            center(graphics, item.name + " · " + (focused.drop() ? item.grade() + " · E 줍기" : focused.price() == 0 ? "E 선택" : focused.price() + " G · E 구매"), room.centerX(), bottom - 40);
            graphics.setFont(sprites.font(11)); graphics.setColor(new Color(230, 222, 213));
            center(graphics, item.description, room.centerX(), bottom - 23);
        }
    }

    // 플레이어 인벤토리의 칸과 보유 아이템 그림을 그린다.
    static void inventory(Graphics2D graphics, MvpSprites sprites, GameSnapshot.Player player) {
        if (player == null) { return; }
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            var items = owned(player);
            int rows = Math.max(1, (items.size() + COLUMNS - 1) / COLUMNS);
            int height = inventoryHeight(player);
            g.clipRect(0, 0, INVENTORY_WIDTH, height + 1);
            g.drawImage(sprites.hudArt().itemPanel(height), 0, 0, null);
            g.setFont(sprites.font(11)); g.setColor(new Color(235, 211, 178));
            g.drawString("보유 아이템  " + items.size(), 9, 17);
            for (int i = 0; i < Math.max(3, items.size()); i++) {
                int x = GRID_LEFT + i % COLUMNS * SLOT_STEP, y = GRID_TOP + i / COLUMNS * SLOT_STEP;
                boolean filled = i < items.size();
                var slot = sprites.hudArt().itemSlot(filled);
                if (slot != null) { g.drawImage(slot, x, y, null); }
                if (!filled) { continue; }
                var icon = sprites.item(items.get(i).id);
                if (icon != null) { g.drawImage(icon, x + 3, y + 3, null); }
            }
            var stats = MvpItemCatalog.stats(player.items());
            int y = GRID_TOP + rows * SLOT_STEP + 18;
            g.setColor(new Color(120, 92, 84)); g.drawLine(9, y - 16, INVENTORY_WIDTH - 10, y - 16);
            g.setColor(new Color(217, 208, 192)); g.setFont(sprites.font(10));
            String[] values = {
                "공격 " + stats.damage(), "치명타 " + stats.critChance() + "%",
                "공격 속도 %.2f배".formatted(stats.attackRate()),
                "이동 속도 %.2f배".formatted(stats.moveSpeed() / MvpGameRules.MOVE_SPEED),
                "사거리 " + (int) stats.range(), "보호막 " + player.shield()
            };
            int step = (INVENTORY_WIDTH - 18) / values.length;
            for (int i = 0; i < values.length; i++) { g.drawString(values[i], 9 + i * step, y); }
        } finally { g.dispose(); }
    }

    // 아이템 문구를 지정한 가로 중심에 맞춰 그린다.
    private static void center(Graphics2D g, String text, int x, int y) {
        g.drawString(text, x - g.getFontMetrics().stringWidth(text) / 2, y);
    }
}
