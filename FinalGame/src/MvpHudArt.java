import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.TexturePaint;
import java.awt.image.BufferedImage;
import javax.swing.Icon;
import javax.swing.ImageIcon;

/** HUD 시트에 있는 금화 명판의 가장자리와 픽셀 무늬를 원래 크기로 이어 붙인다. */
final class MvpHudArt {
    private static final int EDGE = 8, SHELLS = 3;
    private final BufferedImage[][] tiles = new BufferedImage[3][3];
    private final Icon coin;
    private final Icon[] health = new Icon[SHELLS * 2 + 1];

    MvpHudArt(BufferedImage sheet) {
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
        for (int halves = 0; halves < health.length; halves++) {
            BufferedImage strip = new BufferedImage(16 * SHELLS, 18, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = strip.createGraphics();
            try {
                for (int slot = 0; slot < SHELLS; slot++) {
                    int left = switch (Math.clamp(halves - slot * 2, 0, 2)) { case 2 -> 2; case 1 -> 23; default -> 44; };
                    g.drawImage(sheet, slot * 16, 0, (slot + 1) * 16, 18, left, 191, left + 16, 209, null);
                }
            } finally { g.dispose(); }
            health[halves] = new ImageIcon(strip);
        }
    }

    Icon coin() { return coin; }

    Icon shells(int hp, int maxHp) {
        int halves = (int) Math.ceil(Math.clamp(hp / (double) maxHp, 0, 1) * SHELLS * 2);
        return health[halves];
    }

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
