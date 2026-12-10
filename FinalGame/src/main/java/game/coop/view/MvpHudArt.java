import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.TexturePaint;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import javax.swing.Icon;
import javax.swing.ImageIcon;

/** 승인된 HUD 시트의 플레이어 명판, 등껍질, 금화와 보스 체력바를 조립한다. */
final class MvpHudArt {
    private static final int EDGE = 8, SHELLS = 5;
    private final BufferedImage sheet;
    private final BufferedImage[][] tiles = new BufferedImage[3][3];
    private final Icon coin;
    private final Icon[][] health = new Icon[SHELLS + 1][];
    private final BufferedImage[] itemSlots = new BufferedImage[2];
    private final Map<Integer, BufferedImage> itemPanels = new HashMap<>();
    private final Map<Integer, BufferedImage> itemDescriptions = new HashMap<>();

    // HUD 시트에서 골드, 체력과 아이템 UI 조각을 분리한다.
    MvpHudArt(BufferedImage sheet) {
        this.sheet = sheet;
        if (sheet == null || sheet.getWidth() < 272 || sheet.getHeight() < 209) {
            coin = null; return;
        }
        int[] x = {208, 208 + EDGE, 272 - EDGE, 272}, y = {51, 51 + EDGE, 76 - EDGE, 76};
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                tiles[row][col] = sheet.getSubimage(x[col], y[row], x[col + 1] - x[col], y[row + 1] - y[row]);
            }
        }
        coin = new ImageIcon(sheet.getSubimage(67, 191, 16, 16));
        itemSlots[0] = sheet.getSubimage(44, 51, 39, 39);
        itemSlots[1] = sheet.getSubimage(2, 51, 39, 39);
        for (int slots = 1; slots <= SHELLS; slots++) {
            health[slots] = new Icon[slots * MvpGameRules.HEALTH_PER_SHELL + 1];
            for (int halves = 0; halves < health[slots].length; halves++) {
                BufferedImage strip = new BufferedImage(22 * (slots - 1) + 16, 18, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = strip.createGraphics();
                try {
                    for (int slot = 0; slot < slots; slot++) {
                        int left = switch (Math.clamp(halves - slot * 2, 0, 2)) { case 2 -> 2; case 1 -> 23; default -> 44; };
                        g.drawImage(sheet, slot * 22, 0, slot * 22 + 16, 18, left, 191, left + 16, 209, null);
                    }
                } finally { g.dispose(); }
                health[slots][halves] = new ImageIcon(strip);
            }
        }
    }

    // 골드를 나타내는 코인 아이콘을 반환한다.
    Icon coin() { return coin; }

    // 빈 칸 또는 아이템이 든 인벤토리 칸 그림을 반환한다.
    BufferedImage itemSlot(boolean filled) { return itemSlots[filled ? 1 : 0]; }

    // 지정한 높이의 아이템 패널 그림을 재사용하거나 만든다.
    BufferedImage itemPanel(int height) {
        return itemPanels.computeIfAbsent(height, key -> panel(MvpItemArt.INVENTORY_WIDTH, key));
    }

    // 지정한 폭의 아이템 설명 배경을 재사용하거나 만든다.
    BufferedImage itemDescription(int width) {
        return itemDescriptions.computeIfAbsent(width, key -> panel(key, 50));
    }

    // 1 HP마다 반 칸을 표시하고 최대 체력에 맞춰 칸 수도 늘린다.
    Icon shells(int hp, int maxHp) {
        int slots = Math.clamp(Math.ceilDiv((long) maxHp, MvpGameRules.HEALTH_PER_SHELL), 1, SHELLS);
        // 체력 100을 쓰는 구버전·스텁의 HUD는 기존 다섯 칸 비율 표시를 유지한다.
        int halves = maxHp > SHELLS * MvpGameRules.HEALTH_PER_SHELL
                ? (int) Math.ceil(Math.clamp(hp / (double) maxHp, 0, 1) * SHELLS * 2)
                : Math.clamp(hp, 0, maxHp);
        return health[slots] == null ? null : health[slots][halves];
    }

    // 자기 캐릭터나 팀원의 체력 HUD 바탕을 그린다.
    void player(Graphics2D g, boolean local) {
        frame(g, local ? 2 : 174, 2, 170, 43, 0, 0);
        frame(g, 354, 136, 29, 26, 9, 8);
    }

    // 골드 HUD 바탕과 코인 그림을 그린다.
    void gold(Graphics2D g) {
        frame(g, 208, 51, 64, 25, 0, 0);
        frame(g, 67, 191, 16, 16, 7, 3);
    }

    // 보스의 이름과 남은 체력을 HUD에 그린다.
    void boss(Graphics2D g, GameSnapshot.Monster boss, int center, int bottom) {
        int left = center - 173;
        frame(g, 2, 96, 151, 21, center - 76, bottom - 42);
        frame(g, 2, 135, 346, 24, left, bottom - 24);
        int width = (int) Math.ceil(321.0 * boss.hp() / boss.maxHp());
        frame(g, 2, 165, width, 10, left + 12, bottom - 17);
        frame(g, 158, 94, 21, 21, left - 11, bottom - 23);
    }

    // HUD 시트의 한 영역을 지정한 좌표에 그린다.
    private void frame(Graphics2D g, int x, int y, int width, int height, int left, int top) {
        if (sheet != null && width > 0) {
            g.drawImage(sheet, left, top, left + width, top + height, x, y, x + width, y + height, null);
        }
    }

    // 지정한 폭과 높이에 맞춰 HUD 패널 배경을 만든다.
    BufferedImage panel(int width, int height) {
        BufferedImage panel = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = panel.createGraphics();
        try {
            if (tiles[0][0] == null) {
                g.setColor(new Color(52, 40, 48)); g.fillRect(0, 0, width, height);
                g.setColor(new Color(126, 95, 81)); g.drawRect(0, 0, width - 1, height - 1);
            } else {
                int edgeX = Math.min(width / 2, EDGE), edgeY = Math.min(height / 2, EDGE);
                int[] dstX = {0, edgeX, width - edgeX, width}, dstY = {0, edgeY, height - edgeY, height};
                for (int row = 0; row < 3; row++) {
                    for (int col = 0; col < 3; col++) {
                        BufferedImage tile = tiles[row][col];
                        int x = dstX[col], y = dstY[row];
                        g.setPaint(new TexturePaint(tile, new Rectangle(x, y, tile.getWidth(), tile.getHeight())));
                        g.fillRect(x, y, dstX[col + 1] - x, dstY[row + 1] - y);
                    }
                }
            }
        } finally { g.dispose(); }
        return panel;
    }
}
