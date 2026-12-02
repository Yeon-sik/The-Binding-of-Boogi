import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.Objects;
import javax.swing.JPanel;

/** 치장 화면에서 실제 경기와 같은 앞·뒷면 스프라이트를 표시한다. */
final class CostumePreview extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final int WIDTH = 184, HEADROOM = 144, FOOTROOM = 8;
    private final transient GameScreen screen;
    private final RoomMenuArt.MenuButton turn;
    private transient PlayerOutfit shown;
    private String caption = "미리보기";
    private boolean rear;

    CostumePreview(GameScreen screen, String name, String turnName) {
        this.screen = screen;
        setName(name);
        setOpaque(false);
        setVisible(screen != null);
        setFont(RoomMenuArt.FONT.deriveFont(10f));
        getAccessibleContext().setAccessibleName("치장 미리보기");
        turn = new RoomMenuArt.MenuButton("뒷면 보기", turnName, false, null);
        turn.setVisible(screen != null);
        turn.addActionListener(event -> showRear(!rear));
    }

    void setCaption(String caption) {
        if (this.caption.equals(caption)) { return; }
        this.caption = caption;
        getAccessibleContext().setAccessibleName(caption);
        repaint();
    }

    void showOutfit(PlayerOutfit outfit) {
        if (screen == null || Objects.equals(shown, outfit)) { return; }
        shown = outfit;
        updateDescription();
        repaint();
    }

    void showRear(boolean rear) {
        if (this.rear == rear) { return; }
        this.rear = rear;
        turn.setText(rear ? "앞면 보기" : "뒷면 보기");
        updateDescription();
        repaint();
    }

    private void updateDescription() {
        getAccessibleContext().setAccessibleDescription(shown == null ? null : shown.hoodie().label + " 상의 · "
                + shown.body().shell().label + (rear ? " · 뒷면" : " · 앞면"));
    }

    void placeOn(RoomMenuArt.PaperPage page) {
        page.place(this, BoogiMenuArt.CENTER_X - WIDTH / 2, BoogiMenuArt.FEET_Y - HEADROOM, WIDTH, HEADROOM + FOOTROOM);
        page.place(turn, BoogiMenuArt.CENTER_X - 38, BoogiMenuArt.FEET_Y + 14, 76, 18);
    }

    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        if (shown == null) { return; }
        Graphics2D g = RoomMenuArt.pixelGraphics(graphics);
        try {
            double scale = Math.min(getWidth() / (double) WIDTH, getHeight() / (double) (HEADROOM + FOOTROOM));
            int center = getWidth() / 2;
            screen.paintOutfitPreview(g, shown, rear, center, (int) Math.round(HEADROOM * scale), BoogiMenuArt.SCALE * scale);
            g.setFont(getFont());
            caption(g, caption, center, (int) Math.round(13 * scale));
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
