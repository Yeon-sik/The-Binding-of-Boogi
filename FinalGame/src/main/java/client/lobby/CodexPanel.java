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
    private final JButton rewards;
    private final JButton[] marks = new JButton[PlayerOutfit.Mark.values().length];
    private final JButton[] titles = new JButton[Honors.Title.values().length];
    private final transient RoomClientSession session;
    private boolean showingRewards;
    private transient Codex book = Codex.EMPTY;
    private Codex.Page page = Codex.Page.MONSTER;
    private int selected;

    // 도감과 보상 화면의 버튼 및 입력을 연결한다.
    CodexPanel(GameScreen screen, JButton back, JButton rewards, RoomClientSession session,
            java.util.function.BiFunction<String,String,JButton> button) {
        super(null);
        this.screen = screen;
        this.back = back;
        this.rewards = rewards;
        this.session = session;
        add(rewards);
        rewards.addActionListener(e -> showRewards(!showingRewards));
        for (var mark : PlayerOutfit.Mark.values()) {
            var action = button.apply(mark.label, "mark-" + mark.name());
            action.addActionListener(e -> session.equipHonors(new Honors(mark, session.honors().title())));
            add(marks[mark.ordinal()] = action);
        }
        for (var title : Honors.Title.values()) {
            var action = button.apply(title.label, "title-" + title.name());
            action.addActionListener(e -> session.equipHonors(new Honors(session.honors().mark(), title)));
            add(titles[title.ordinal()] = action);
        }
        showRewards(false);
        setName("codexBook");
        setBackground(new Color(41, 31, 32));
        add(back);
        addMouseListener(new MouseAdapter() {
            // 클릭 위치로 도감 탭이나 항목을 선택한다.
            @Override public void mousePressed(MouseEvent e) {
                if (showingRewards) { return; }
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

    // 도감에 사용할 단축키를 등록한다.
    private void key(int key, Runnable action) {
        registerKeyboardAction(e -> action.run(), KeyStroke.getKeyStroke(key, 0), WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
    }
    // 도감 탭을 앞뒤로 순환한다.
    private void turn(int delta) {
        if (showingRewards) { return; }
        var pages = Codex.Page.values();
        selectPage(pages[Math.floorMod(page.ordinal() + delta, pages.length)]);
    }
    // 지정한 도감 탭을 열고 첫 항목을 선택한다.
    private void selectPage(Codex.Page next) { page = next; selected = 0; repaint(); }
    // 범위 안의 도감 항목을 선택한다.
    private void select(int index) {
        if (index >= 0 && index < entries().size()) { selected = index; repaint(); }
    }
    // 현재 탭에 속한 도감 항목을 가져온다.
    private List<Codex.Entry> entries() { return Codex.BOOK.stream().filter(e -> e.page() == page).toList(); }
    // 서버에서 받은 도감 기록을 반영하고 보상 화면을 갱신한다.
    void updateBook(Codex next) {
        if (next == null) { selectPage(Codex.Page.MONSTER); next = Codex.EMPTY; }
        book = next;
        refreshRewards();
    }
    // 도감 기준 크기를 패널 안에 맞출 배율을 계산한다.
    private double scale() { return Math.max(0.01, Math.min(getWidth() / 560.0, getHeight() / 315.0)); }
    // 가운데 정렬된 도감의 왼쪽 좌표를 계산한다.
    private int left() { return (int) ((getWidth() - 560 * scale()) / 2); }
    // 가운데 정렬된 도감의 위쪽 좌표를 계산한다.
    private int top() { return (int) ((getHeight() - 315 * scale()) / 2); }
    // 현재 패널 크기에 맞춰 도감 버튼을 배치한다.
    @Override public void doLayout() {
        double s = scale();
        place(back, 458, 274, 64, 22, 13, s);
        place(rewards, 342, 274, 106, 22, 12, s);
        for (int i = 0; i < marks.length; i++) { place(marks[i], 173, 96 + i*38, 84, 21, 11, s); }
        for (int i = 0; i < titles.length; i++) { place(titles[i], 425, 84 + i*28, 80, 19, 10, s); }
    }

    // 도감 기준 좌표로 버튼의 위치, 크기, 글꼴을 설정한다.
    private void place(JButton button, int x, int y, int w, int h, int font, double s) {
        button.setBounds(left() + (int) (x*s), top() + (int) (y*s), (int) (w*s), (int) (h*s));
        button.setFont(RoomMenuArt.FONT.deriveFont((float) (font*s)));
    }

    // 현재 탭의 도감 항목과 세부 정보 또는 보상 화면을 그린다.
    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.translate(left(), top()); g.scale(scale(), scale());
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
            rect(g, new Color(101, 53, 40), 29, 39, 502, 230);
            for (var tab : Codex.Page.values()) {
                if (showingRewards) { break; }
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
            if (showingRewards) { paintRewards(g); return; }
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
            label(g, "도감   " + book.found() + " / " + Codex.BOOK.size() + "   " + percent() + "%", 99, 290, 14, PAPER);
            label(g, "방향키 선택    PgUp / PgDn 이동", 251, 290, 10, FAINT);
        } finally { g.dispose(); }
    }

    // 전체 도감의 발견 비율을 백분율로 계산한다.
    private int percent() { return book.found() * 100 / Codex.BOOK.size(); }

    // 도감과 보상 화면을 전환한다.
    void showRewards(boolean visible) {
        showingRewards = visible;
        rewards.setText(visible ? "도감 보기" : "보상 · 칭호");
        for (var button : marks) { button.setVisible(visible); }
        for (var button : titles) { button.setVisible(visible); }
        refreshRewards();
    }

    // 해금 여부와 장착 상태를 보상 버튼에 반영한다.
    void refreshRewards() {
        if (showingRewards) {
            var view = session.view();
            for (var mark : PlayerOutfit.Mark.values()) {
                setChoice(marks[mark.ordinal()], mark.label, mark == session.honors().mark(),
                        book.found() >= Honors.required(mark), view.busy());
            }
            for (var title : Honors.Title.values()) {
                setChoice(titles[title.ordinal()], title.label, title == session.honors().title(),
                        title.unlocked(view.achievements()), view.busy());
            }
        }
        repaint();
    }

    // 해금 및 장착 상태에 맞게 보상 버튼 문구와 활성 여부를 바꾼다.
    private static void setChoice(JButton button, String label, boolean selected, boolean unlocked, boolean busy) {
        button.setText(label + (selected ? " 착용" : unlocked ? "" : " 잠김"));
        button.setEnabled(unlocked && !selected && !busy);
    }

    // 사용할 수 있는 표식과 칭호 목록을 그린다.
    private void paintRewards(Graphics2D g) {
        label(g, "도감 장식", 157, 66, 16, RUST);
        label(g, "업적 칭호", 403, 66, 16, RUST);
        for (var mark : PlayerOutfit.Mark.values()) {
            int y = 107 + mark.ordinal()*38;
            if (session.honors().mark() == mark) { rect(g, RUST, 169, y-10, 3, 18); }
            if (mark == PlayerOutfit.Mark.NONE) { label(g, "장식 해제", 111, y+4, 12, INK); continue; }
            MvpDiscoveryMark.paint(g, mark, 73, y, 2);
            label(g, mark.percent + "%   " + Honors.required(mark) + "종", 131, y+4, 12, INK);
        }
        var stats = session.view().achievements();
        for (var title : Honors.Title.values()) {
            int y = 97 + title.ordinal()*28;
            if (session.honors().title() == title) { rect(g, RUST, 421, y-11, 3, 16); }
            var goal = title.goal;
            if (goal == null) { label(g, "칭호 해제", 359, y, 11, INK); continue; }
            label(g, goal.label, 359, y-5, 11, INK);
            label(g, (stats == null ? 0 : goal.count(stats)) + " / " + goal.target, 359, y+7, 10, RUST);
        }
        rect(g, FAINT, 50, 281, 116, 8);
        rect(g, new Color(157, 202, 99), 50, 281, 116*percent()/100, 8);
        label(g, percent() + "%", 192, 290, 12, PAPER);
        label(g, "선택하면 바로 저장", 269, 290, 11, FAINT);
    }

    // 발견 여부와 항목 종류에 맞춰 도감 초상을 그린다.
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
    // 지정한 색으로 도감 화면의 사각형을 채운다.
    private static void rect(Graphics2D g, Color color, int x, int y, int w, int h) {
        g.setColor(color); g.fillRect(x,y,w,h);
    }
    // 도감 문구의 길이에 맞춰 글꼴을 조절해 그린다.
    private static void label(Graphics2D g, String text, int x, int y, int size, Color color) {
        g.setColor(color);
        g.setFont(RoomMenuArt.FONT.deriveFont((float) size));
        int width = g.getFontMetrics().stringWidth(text);
        if (width > 206) { g.setFont(RoomMenuArt.FONT.deriveFont(size * 206f / width)); }
        g.drawString(text, x - g.getFontMetrics().stringWidth(text)/2, y);
    }
}
