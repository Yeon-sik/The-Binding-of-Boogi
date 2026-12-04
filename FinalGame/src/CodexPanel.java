import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.KeyStroke;

/** 펼친 종이 도감. 그림과 입력은 같은 560×315 좌표계를 쓴다. */
final class CodexPanel extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final Color INK = new Color(56, 40, 33), RUST = new Color(144, 53, 36);
    private static final Color PAPER = new Color(245, 224, 176), FAINT = new Color(212, 181, 133);
    private final transient GameScreen screen;
    private final transient HashMap<String, BufferedImage> art = new HashMap<>();
    private final JButton back;
    private transient Codex book = Codex.EMPTY;
    private Codex.Page page = Codex.Page.MONSTER;
    private int selected;

    CodexPanel(GameScreen screen, JButton back) {
        super(null);
        this.screen = screen;
        this.back = back;
        setName("codexBook");
        setBackground(new Color(41, 31, 32));
        add(back);
        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                int x = (int) ((e.getX() - left()) / scale()), y = (int) ((e.getY() - top()) / scale());
                if (y >= 17 && y < 46 && x >= 46 && (x - 46) / 68 < Codex.Page.values().length) {
                    selectPage(Codex.Page.values()[(x - 46) / 68]);
                } else if (x >= 54 && x < 259 && y >= 84 && y < 252) {
                    select((y - 84) / 42 * 5 + (x - 54) / 41);
                }
            }
        });
        key(KeyEvent.VK_ESCAPE, back::doClick);
        key(KeyEvent.VK_LEFT, () -> select(selected - 1));
        key(KeyEvent.VK_RIGHT, () -> select(selected + 1));
        key(KeyEvent.VK_UP, () -> select(selected - 5));
        key(KeyEvent.VK_DOWN, () -> select(selected + 5));
        key(KeyEvent.VK_PAGE_DOWN, () -> turn(1));
        key(KeyEvent.VK_PAGE_UP, () -> turn(-1));
    }

    private void key(int key, Runnable action) {
        registerKeyboardAction(e -> action.run(), KeyStroke.getKeyStroke(key, 0), WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
    }
    private void turn(int delta) {
        var pages = Codex.Page.values();
        selectPage(pages[Math.floorMod(page.ordinal() + delta, pages.length)]);
    }
    private void selectPage(Codex.Page next) { page = next; selected = 0; repaint(); }
    private void select(int index) {
        if (index >= 0 && index < entries().size()) { selected = index; repaint(); }
    }
    private List<Codex.Entry> entries() { return Codex.BOOK.stream().filter(e -> e.page() == page).toList(); }
    void updateBook(Codex next) {
        if (next == null) { selectPage(Codex.Page.MONSTER); next = Codex.EMPTY; }
        book = next;
        repaint();
    }
    private double scale() { return Math.max(0.01, Math.min(getWidth() / 560.0, getHeight() / 315.0)); }
    private int left() { return (int) ((getWidth() - 560 * scale()) / 2); }
    private int top() { return (int) ((getHeight() - 315 * scale()) / 2); }
    @Override public void doLayout() {
        double s = scale();
        back.setBounds(left() + (int) (458*s), top() + (int) (274*s), (int) (64*s), (int) (22*s));
        back.setFont(RoomMenuArt.FONT.deriveFont((float) (13*s)));
    }

    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.translate(left(), top()); g.scale(scale(), scale());
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
            rect(g, new Color(101, 53, 40), 29, 39, 502, 230);
            for (var tab : Codex.Page.values()) {
                int x = 46 + 68 * tab.ordinal();
                rect(g, page == tab ? PAPER : FAINT, x, 17, 64, 29);
                label(g, switch (tab) { case MONSTER -> "몬스터"; case BOSS -> "보스"; case ITEM -> "아이템"; }, x+32, 35, 13, INK);
            }
            for (int x : new int[]{36, 282}) {
                rect(g, FAINT, x, 45, 242, 217);
                rect(g, PAPER, x, 42, 242, 216);
                for (int i = 0; i < 470; i++) {
                    rect(g, new Color(124, 75, 32, 19), x + (i*71 % 240), 44 + (i*i*17+i*13) % 211, 2, 1);
                }
                rect(g, FAINT, x+17, 75, 208, 1);
            }
            rect(g, FAINT, 273, 44, 5, 213);
            rect(g, FAINT, 282, 44, 5, 213);
            var entries = entries();
            long found = entries.stream().filter(e -> book.entries().containsKey(e.id())).count();
            label(g, "발견한 기록   " + found + " / " + entries.size(), 157, 66, 14, INK);
            for (int i = 0; i < entries.size(); i++) {
                int x = 54 + i%5*41, y = 84 + i/5*42;
                var e = entries.get(i);
                boolean known = book.entries().containsKey(e.id());
                rect(g, selected == i ? RUST : FAINT, x, y, 37, 37);
                rect(g, selected == i ? new Color(255, 243, 203) : new Color(231, 204, 156), x+2, y+2, 33, 33);
                portrait(g, e, known, x+18, y+18, 30);
            }
            var entry = entries.get(selected);
            var count = book.entries().get(entry.id());
            label(g, count == null ? "???" : entry.name(), 403, 67, 17, RUST);
            portrait(g, entry, count != null, 403, 118, 76);
            if (count == null) {
                label(g, "아직 발견하지 못했습니다", 403, 182, 13, INK);
                label(g, page == Codex.Page.ITEM ? "직접 획득하면 기록됩니다" : "함께 처치하면 기록됩니다", 403, 207, 11, RUST);
            } else {
                label(g, entry.detail(), 403, 173, 12, RUST);
                label(g, entry.pattern(), 403, 194, 11, INK);
                label(g, entry.note(), 403, 210, 11, INK);
                label(g, (page == Codex.Page.ITEM ? "획득  " : "팀 처치  ") + count.total() + "회" + (page == Codex.Page.BOSS
                        ? "     무피격  " + count.flawless() + "회" : ""), 403, 240, 13, RUST);
            }
            label(g, "도감   " + book.found() + " / " + Codex.BOOK.size(), 96, 290, 14, PAPER);
            label(g, "방향키로 선택     PgUp / PgDn  책장 넘기기", 297, 290, 11, FAINT);
        } finally { g.dispose(); }
    }

    private void portrait(Graphics2D g, Codex.Entry e, boolean known, int x, int y, int size) {
        if (!known && e.page() == Codex.Page.ITEM) { label(g, "???", x, y+4, 11, INK); return; }
        BufferedImage image = art.computeIfAbsent(e.id() + known, key -> {
            var original = screen == null ? null : screen.discoveryArt(e.id());
            if (original == null) { return null; }
            int l = original.getWidth(), t = original.getHeight(), r = 0, b = 0;
            var copy = new BufferedImage(l, t, BufferedImage.TYPE_INT_ARGB);
            for (int j = 0; j < copy.getHeight(); j++) {
                for (int i = 0; i < copy.getWidth(); i++) {
                    int pixel = original.getRGB(i,j);
                    if ((pixel >>> 24) == 0) { continue; }
                    l = Math.min(l,i); t = Math.min(t,j); r = Math.max(r,i); b = Math.max(b,j);
                    copy.setRGB(i,j,known ? pixel : 0xff191617);
                }
            }
            return r < l ? null : copy.getSubimage(l,t,r-l+1,b-t+1);
        });
        if (image == null) { label(g, "?", x, y+5, 15, INK); return; }
        double factor = (double) size / Math.max(image.getWidth(), image.getHeight());
        int w = (int) (image.getWidth()*factor), h = (int) (image.getHeight()*factor);
        g.drawImage(image, x-w/2, y-h/2, w, h, null);
    }
    private static void rect(Graphics2D g, Color color, int x, int y, int w, int h) {
        g.setColor(color); g.fillRect(x,y,w,h);
    }
    private static void label(Graphics2D g, String text, int x, int y, int size, Color color) {
        g.setColor(color);
        g.setFont(RoomMenuArt.FONT.deriveFont((float) size));
        int width = g.getFontMetrics().stringWidth(text);
        if (width > 206) { g.setFont(RoomMenuArt.FONT.deriveFont(size * 206f / width)); }
        g.drawString(text, x - g.getFontMetrics().stringWidth(text)/2, y);
    }
}
