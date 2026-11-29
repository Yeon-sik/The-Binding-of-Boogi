import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import javax.swing.JPanel;

/** Displays the same front or rear idle art used by the selected in-game outfit. */
final class CostumePreview extends JPanel {
    private static final long serialVersionUID = 1L;
    private record Views(BufferedImage front, BufferedImage back) { }
    private static final Map<PlayerOutfit, Views> BODIES = bodyImages();
    private static final BufferedImage CROWN = crownImage();
    private transient PlayerOutfit outfit = PlayerOutfit.DEFAULT;
    private boolean rear;

    CostumePreview() {
        setName("costumePreview");
        setOpaque(false);
        getAccessibleContext().setAccessibleName("코스튬 미리보기");
        updateDescription();
    }

    void setOutfit(PlayerOutfit outfit, boolean rear) {
        if (this.outfit.equals(outfit) && this.rear == rear) { return; }
        this.outfit = outfit;
        this.rear = rear;
        updateDescription();
        repaint();
    }

    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = RoomMenuArt.pixelGraphics(graphics);
        try {
            int size = Math.min(getWidth(), getHeight());
            double scale = size / 64.0;
            int left = (getWidth() - size) / 2;
            int top = getHeight() - size;
            Views views = BODIES.getOrDefault(new PlayerOutfit(false, outfit.mintHoodie(), outfit.woodenShell()),
                    BODIES.get(PlayerOutfit.DEFAULT));
            if (views != null) { g.drawImage(rear ? views.back() : views.front(), left, top, size, size, null); }
            if (outfit.crown() && !rear && CROWN != null) {
                int width = (int) Math.round(CROWN.getWidth() * scale);
                int height = (int) Math.round(CROWN.getHeight() * scale);
                g.drawImage(CROWN, left + (size - width) / 2, top - (int) Math.round(scale), width, height, null);
            }
        } finally { g.dispose(); }
    }

    private void updateDescription() {
        getAccessibleContext().setAccessibleDescription(MvpBoogiSprites.HoodieColor.from(outfit).label() + " 상의"
                + (outfit.crown() ? "와 황금 왕관" : "") + (outfit.woodenShell() ? "와 나무 등딱지" : "")
                + (rear ? " 뒷면" : ""));
    }

    private static Map<PlayerOutfit, Views> bodyImages() {
        var images = new HashMap<PlayerOutfit, Views>();
        for (var color : MvpBoogiSprites.HoodieColor.values()) {
            for (boolean wood : new boolean[] {false, true}) {
                try {
                    images.put(new PlayerOutfit(false, color == MvpBoogiSprites.HoodieColor.MINT, wood),
                            new Views(color.preview(wood, MvpPlayerAnimation.Facing.DOWN), color.preview(wood, MvpPlayerAnimation.Facing.UP)));
                } catch (IOException error) { logMissingImage(error); }
            }
        }
        return images;
    }

    private static BufferedImage crownImage() {
        try { return MvpBoogiSprites.read("costumes/crown.png", 60, 9).getSubimage(0, 0, 15, 9); }
        catch (IOException error) { logMissingImage(error); return null; }
    }

    private static void logMissingImage(IOException error) {
        System.getLogger(CostumePreview.class.getName()).log(System.Logger.Level.WARNING, "Costume preview asset unavailable", error);
    }
}
