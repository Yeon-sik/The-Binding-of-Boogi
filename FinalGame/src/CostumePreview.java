import java.awt.Graphics;
import java.awt.Graphics2D;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/** 치장 화면에서 실제 경기와 같은 앞·뒷면 스프라이트를 표시한다. */
final class CostumePreview extends JPanel {
    private static final long serialVersionUID = 1L;
    private final transient GameScreen screen;
    private transient PlayerOutfit requested;
    private transient PlayerOutfit shown;
    private String caption = "미리보기";

    CostumePreview(GameScreen screen) {
        this.screen = screen;
        setName("costumePreview");
        setOpaque(false);
        setVisible(screen != null);
        setFont(RoomMenuArt.FONT.deriveFont(10f));
        getAccessibleContext().setAccessibleName("치장 미리보기");
    }

    void setCaption(String caption) {
        if (this.caption.equals(caption)) { return; }
        this.caption = caption;
        getAccessibleContext().setAccessibleName(caption);
        repaint();
    }

    void showOutfit(PlayerOutfit outfit) {
        if (screen == null || outfit.equals(requested)) { return; }
        requested = outfit;
        var preparation = screen.prepareOutfit(outfit);
        if (preparation.isDone()) { showPrepared(outfit); }
        else { preparation.thenRun(() -> SwingUtilities.invokeLater(() -> showPrepared(outfit))); }
    }

    private void showPrepared(PlayerOutfit outfit) {
        if (!outfit.equals(requested)) { return; }
        shown = outfit;
        getAccessibleContext().setAccessibleDescription(outfit.hoodie().label + " 상의 · " + outfit.body().shell().label
                + " · 앞면과 뒷면");
        repaint();
    }

    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        if (shown == null) { return; }
        Graphics2D g = RoomMenuArt.pixelGraphics(graphics);
        try {
            double scale = Math.min(getWidth() / 184.0, getHeight() / 106.0);
            int feet = (int) Math.round(scale * 87);
            int front = getWidth() / 4;
            int back = getWidth() * 3 / 4;
            screen.paintOutfitPreview(g, shown, false, front, feet, scale * 1.12);
            screen.paintOutfitPreview(g, shown, true, back, feet, scale * 1.12);
            g.setFont(getFont());
            caption(g, caption, getWidth() / 2, (int) Math.round(12 * scale));
            caption(g, "앞면", front, (int) Math.round(102 * scale));
            caption(g, "뒷면", back, (int) Math.round(102 * scale));
        } finally { g.dispose(); }
    }

    private static void caption(Graphics2D g, String text, int center, int baseline) {
        int left = center - g.getFontMetrics().stringWidth(text) / 2;
        g.setColor(RoomMenuArt.BACKGROUND);
        g.drawString(text, left + 1, baseline + 1);
        g.setColor(RoomMenuArt.CREAM);
        g.drawString(text, left, baseline);
    }
}
