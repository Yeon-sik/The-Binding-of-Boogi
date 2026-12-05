import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.FocusEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.random.RandomGenerator;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/** 메모판 시안의 원본 픽셀 좌표에 Swing 컨트롤과 스프라이트를 함께 배치한다. */
final class RoomMenuArt {
    private static final int SCENE_WIDTH = 558;
    private static final int SCENE_HEIGHT = 314;
    static final Color BACKGROUND = new Color(0x111426);
    static final Color INK = new Color(0x222739);
    static final Color MUTED = new Color(0x665044);
    static final Color WINE = new Color(0x76384C);
    static final Color CREAM = new Color(0xFFEDD8);
    static final Color PAPER = new Color(0xD1B498);
    static final Color GREEN = new Color(0x354E41);
    static final Font FONT = loadFont();

    private static final String SCENE = "scene-layers-v1/";
    private static final String ENTRANCE = SCENE + "entrance/";
    private static final BufferedImage BACKDROP = image(SCENE + "dungeon-background.png");
    private static final BufferedImage BOARD = image(SCENE + "memo-board.png");
    // Native positions and opacities from scene-layers-v1/entrance/atlas.json.
    private static final Layer LAMP_GLOW = new Layer(ENTRANCE + "lamp-glow.png", 334, 13);
    private static final Layer BOOGI_SHADOW = new Layer(ENTRANCE + "boogi-shadow.png", 366, 258);
    private static final BoogiMenuArt BOOGI = loadBoogi();
    private static final Layer MENU_PAPER = note("menu-paper", 57, 103);
    // The order and native positions match scene-layers-v1/notes/atlas.json.
    private static final List<Layer> NOTES = List.of(
            note("lower-note", 29, 203),
            MENU_PAPER,
            note("school-note", 16, 123),
            note("side-note", 228, 151));
    private static final BufferedImage POPUPS = image("rooms-v1/popup-parts.png");
    private static final BufferedImage DOODLES = image("drawing-motion-v1/drawing-sheet.png");
    private static final BufferedImage ROOM_DOODLES = image("rooms-v1/drawings/paper-drawing-sheet.png");

    private RoomMenuArt() { }

    enum Decorations { NONE, MAIN, LOGIN, SETTINGS, ROOMS, LOBBY, WARDROBE }

    enum Lamp {
        OFF("off", 0, 58), DIM("dim", 88, 144), ON("on", 255, 255);

        private final Layer sprite;
        private final int glowOpacity;
        private final int shadowOpacity;

        // 램프 상태별 그림과 빛 및 그림자 투명도를 설정한다.
        Lamp(String asset, int glowOpacity, int shadowOpacity) {
            sprite = new Layer(ENTRANCE + "lamp-" + asset + ".png", 403, 0);
            this.glowOpacity = glowOpacity;
            this.shadowOpacity = shadowOpacity;
        }
    }

    static final class LampAnimation {
        static final long DIM_NANOS = 190_000_000L;
        private static final long FLICKER_NANOS = 140_000_000L;
        private final RandomGenerator random;
        private boolean on;
        private long changedAt;
        private long nextFlickerAt;

        // 램프 애니메이션의 시작 시간과 난수를 설정한다.
        LampAnimation(long now, RandomGenerator random) {
            this.random = random;
            changedAt = now - DIM_NANOS;
        }

        // 램프 켜짐 상태를 갱신하고 다음 깜빡임을 예약한다.
        void setOn(boolean on, long now) {
            if (this.on == on) { return; }
            this.on = on;
            changedAt = now;
            if (on) { scheduleFlicker(now); }
        }

        // 경과 시간과 깜빡임 일정에 맞는 램프 프레임을 고른다.
        Lamp frame(long now) {
            if (now - changedAt < DIM_NANOS) { return Lamp.DIM; }
            if (!on) { return Lamp.OFF; }
            long flickerAge = now - nextFlickerAt;
            if (flickerAge >= FLICKER_NANOS) { scheduleFlicker(now); }
            return flickerAge >= 0 && flickerAge < FLICKER_NANOS ? Lamp.DIM : Lamp.ON;
        }

        // 다음 램프 깜빡임 시각을 임의로 정한다.
        private void scheduleFlicker(long now) {
            nextFlickerAt = now + random.nextLong(5_000, 11_001) * 1_000_000L;
        }
    }

    private record Layer(BufferedImage art, int x, int y) {
        // 이미지 파일을 읽어 메뉴 장면의 지정 좌표에 배치할 레이어를 만든다.
        Layer(String relative, int x, int y) { this(image(relative), x, y); }
        // 메뉴 레이어를 지정된 좌표에 그린다.
        void paint(Graphics2D g) {
            if (art != null) { g.drawImage(art, x, y, null); }
        }
        // 메뉴 레이어를 지정된 투명도로 그린다.
        void paint(Graphics2D g, int opacity) {
            if (art == null || opacity == 0) { return; }
            var composite = g.getComposite();
            g.setComposite(AlphaComposite.SrcOver.derive(opacity / 255f));
            try { paint(g); }
            finally { g.setComposite(composite); }
        }
    }

    // 메뉴에 사용할 부기 스프라이트를 불러온다.
    private static BoogiMenuArt loadBoogi() {
        BufferedImage sprite = readImage("sprites/pixel-grid-v2/boogi-idle-64.png");
        return sprite != null && sprite.getWidth() == 64 && sprite.getHeight() == 64 ? new BoogiMenuArt(sprite) : null;
    }

    // 지정한 메모 그림을 메뉴 레이어로 만든다.
    private static Layer note(String name, int x, int y) { return new Layer(SCENE + "notes/" + name + ".png", x, y); }

    static final class PaperPage extends JPanel {
        private static final long serialVersionUID = 1L;
        private record Placement(JComponent component, Rectangle bounds, Font font) { }
        private final transient List<Placement> controls = new ArrayList<>();
        private final Decorations decorations;
        private boolean titleVisible = true;
        private final transient Supplier<Lamp> lamp;
        private final transient Predicate<Graphics2D> characterPainter;

        // 종이 메뉴의 장식, 램프와 캐릭터 그리기를 설정한다.
        PaperPage(Decorations decorations, Supplier<Lamp> lamp, Predicate<Graphics2D> characterPainter) {
            super(null);
            this.decorations = decorations;
            this.lamp = lamp;
            this.characterPainter = characterPainter;
            setBackground(BACKGROUND);
        }

        // 메뉴 기준 좌표에 배치할 컴포넌트를 등록한다.
        void place(JComponent component, int x, int y, int width, int height) {
            controls.add(new Placement(component, new Rectangle(x, y, width, height), component.getFont()));
            add(component);
        }

        // 현재 패널의 크기에 맞춰 메뉴 컴포넌트를 배치한다.
        @Override public void doLayout() {
            Rectangle canvas = viewport();
            double scale = canvas.width / (double) SCENE_WIDTH;
            for (Placement placement : controls) {
                Rectangle bounds = placement.bounds();
                JComponent component = placement.component();
                int x = (int) Math.round(bounds.x * scale);
                int y = (int) Math.round(bounds.y * scale);
                int right = (int) Math.round((bounds.x + bounds.width) * scale);
                int bottom = (int) Math.round((bounds.y + bounds.height) * scale);
                component.setBounds(canvas.x + x, canvas.y + y, right - x, bottom - y);
                Font base = placement.font();
                if (base != null) {
                    float size = Math.max(1, Math.round(base.getSize2D() * scale));
                    if (component.getFont().getSize2D() != size) { component.setFont(base.deriveFont(size)); }
                }
            }
        }

        // 패널 안에서 종횡비를 유지한 메뉴 영역을 계산한다.
        private Rectangle viewport() {
            double scale = Math.min(getWidth() / (double) SCENE_WIDTH, getHeight() / (double) SCENE_HEIGHT);
            int width = (int) Math.round(SCENE_WIDTH * scale);
            int height = (int) Math.round(SCENE_HEIGHT * scale);
            return new Rectangle((getWidth() - width) / 2, (getHeight() - height) / 2, width, height);
        }

        // 지금 배율을 적용한 메뉴 타이틀의 위치와 크기를 구한다.
        Rectangle titleBounds() {
            Rectangle scene = viewport();
            double sx = scene.width / (double) SCENE_WIDTH, sy = scene.height / (double) SCENE_HEIGHT;
            return new Rectangle(scene.x + (int) Math.round(RoomTitleArt.X * sx), scene.y + (int) Math.round(RoomTitleArt.Y * sy),
                    (int) Math.round(RoomTitleArt.WIDTH * sx), (int) Math.round(RoomTitleArt.HEIGHT * sy));
        }

        // 종이 메뉴의 타이틀 표시 여부를 바꾼다.
        void showTitle(boolean visible) { titleVisible = visible; repaint(); }

        // 마우스 위치를 메뉴 좌표로 바꿔 부기의 시선을 계산한다.
        private BoogiMenuArt.Gaze gaze(Rectangle canvas) {
            Point mouse = isShowing() ? getMousePosition(true) : null;
            if (mouse == null || canvas.isEmpty()) { return BoogiMenuArt.FORWARD; }
            double sceneX = (mouse.x - canvas.x) * (double) SCENE_WIDTH / canvas.width;
            double sceneY = (mouse.y - canvas.y) * (double) SCENE_HEIGHT / canvas.height;
            return BoogiMenuArt.lookAt(sceneX, sceneY);
        }

        // 메뉴의 배경과 장식을 현재 뷰포트에 그린다.
        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = pixelGraphics(graphics);
            try {
                Rectangle canvas = viewport();
                g.translate(canvas.x, canvas.y);
                g.scale(canvas.width / (double) SCENE_WIDTH, canvas.height / (double) SCENE_HEIGHT);
                paintScene(g, decorations, lamp.get(), gaze(canvas), characterPainter, titleVisible);
            } finally { g.dispose(); }
        }
    }

    static final class MenuButton extends JButton {
        private static final long serialVersionUID = 1L;
        private final MvpPaperButton.Icon art;
        private boolean mousePress;

        // 메뉴 버튼의 이미지와 기본 글꼴 및 상태를 설정한다.
        MenuButton(String text, String name, MvpPaperButton.Icon art) {
            super(text);
            this.art = art;
            setName(name);
            setFont(FONT.deriveFont(11f));
            setContentAreaFilled(false);
            setBorderPainted(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(110, 38));
            addHierarchyListener(event -> {
                if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && !isShowing()) {
                    cancelMousePress();
                }
            });
        }

        // 마우스 누름과 놓기를 처리해 메뉴 버튼을 실행한다.
        @Override protected void processMouseEvent(MouseEvent event) {
            switch (event.getID()) {
                case MouseEvent.MOUSE_PRESSED -> {
                    if (isEnabled() && SwingUtilities.isLeftMouseButton(event) && contains(event.getPoint())) { mousePress = true; }
                }
                case MouseEvent.MOUSE_EXITED -> {
                    if (mousePress) { cancelMousePress(); }
                }
                case MouseEvent.MOUSE_RELEASED -> {
                    if (SwingUtilities.isLeftMouseButton(event)) {
                        if (mousePress && !contains(event.getPoint())) { cancelMousePress(); }
                        mousePress = false;
                    }
                }
                default -> { }
            }
            super.processMouseEvent(event);
        }

        // 누른 채 버튼 밖으로 드래그하면 클릭을 취소한다.
        @Override protected void processMouseMotionEvent(MouseEvent event) {
            if (mousePress && event.getID() == MouseEvent.MOUSE_DRAGGED && !contains(event.getPoint())) {
                cancelMousePress();
            }
            super.processMouseMotionEvent(event);
        }

        // 메뉴 버튼이 포커스를 잃으면 마우스 누름을 취소한다.
        @Override protected void processFocusEvent(FocusEvent event) {
            if (event.getID() == FocusEvent.FOCUS_LOST) { cancelMousePress(); }
            super.processFocusEvent(event);
        }

        // 마우스 누름을 취소하고 버튼 모델을 초기화한다.
        private void cancelMousePress() {
            if (mousePress) {
                mousePress = false;
                getModel().setArmed(false);
                getModel().setPressed(false);
            }
            getModel().setRollover(false);
        }

        // 현재 눌림과 포커스 상태에 맞는 버튼 프레임을 그린다.
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = pixelGraphics(graphics);
            try {
                int phase = art == MvpPaperButton.Icon.ROOMS ? 2 : 0;
                MvpPaperButton.paint(this, g, art, FONT, animationFrame(280, phase));
            } finally { g.dispose(); }
        }
    }

    // 방 목록 한 행의 상태별 배경을 그린다.
    static void roomRow(Graphics2D g, int state, Rectangle bounds) {
        if (!tile(g, POPUPS, 2 + state * 144, 2, 140, 22, bounds.x, bounds.y, bounds.width, bounds.height)) {
            g.setColor(state == 1 ? PAPER.brighter() : PAPER);
            g.fill(bounds);
        }
    }

    // 대기실 참가자 자리의 테두리와 초상 배경을 그린다.
    static void playerSlot(Graphics2D g, int state, int width, int height, boolean showPortrait) {
        int source = 2 + state * 144;
        int edge = Math.min(width / 2, height / 4);
        if (tile(g, POPUPS, source, 72, 16, 66, 0, 0, edge, height)) {
            tile(g, POPUPS, source + 16, 72, 35, 66, edge, 0, width - 2 * edge, height);
            tile(g, POPUPS, source + 51, 72, 16, 66, width - edge, 0, edge, height);
        } else {
            g.setColor(state == 1 ? new Color(0xC8C7A7) : PAPER);
            g.fillRect(0, 0, width, height);
        }
        if (showPortrait && state != 2) {
            tile(g, POPUPS, 2, 492, 41, 35, 13 * height / 67, 16 * height / 66,
                    41 * height / 67, 35 * height / 66);
        }
    }

    // 픽셀 이미지에 맞는 렌더링 설정으로 그래픽을 복제한다.
    static Graphics2D pixelGraphics(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        return g;
    }

    /** 암전 에셋의 순서대로 배경, 조명, 그림자, 부기, 전등을 합성한다. */
    static void paintDungeon(Graphics2D g, Lamp lamp, BoogiMenuArt.Gaze gaze) {
        paintDungeon(g, lamp, gaze, true, null);
    }

    // 조명 밝기에 맞춰 메뉴 캐릭터의 그림자를 그린다.
    static void paintOutfitShadow(Graphics2D g, Lamp lamp, int center, float amount) {
        if (amount <= 0f) { return; }
        Graphics2D shadow = (Graphics2D) g.create();
        try {
            shadow.translate(center - BoogiMenuArt.CENTER_X, 0);
            BOOGI_SHADOW.paint(shadow, Math.round(lamp.shadowOpacity * amount));
        } finally { shadow.dispose(); }
    }

    // 던전 메뉴 배경에 램프와 시선이 적용된 부기를 그린다.
    private static void paintDungeon(Graphics2D g, Lamp lamp, BoogiMenuArt.Gaze gaze, boolean showBoogi,
            Predicate<Graphics2D> characterPainter) {
        if (BACKDROP != null) { g.drawImage(BACKDROP, 0, 0, null); }
        else {
            g.setColor(BACKGROUND);
            g.fillRect(0, 0, SCENE_WIDTH, SCENE_HEIGHT);
        }
        LAMP_GLOW.paint(g, lamp.glowOpacity);
        if (showBoogi) {
            BOOGI_SHADOW.paint(g, lamp.shadowOpacity);
            if ((characterPainter == null || !characterPainter.test(g)) && BOOGI != null) { BOOGI.paint(g, gaze); }
        }
        lamp.sprite.paint(g);
    }

    // 현재 페이지 종류에 맞춰 메뉴 배경과 장식, 타이틀을 그린다.
    private static void paintScene(Graphics2D g, Decorations decorations, Lamp lamp, BoogiMenuArt.Gaze gaze,
            Predicate<Graphics2D> characterPainter, boolean titleVisible) {
        paintDungeon(g, lamp, gaze, decorations != Decorations.WARDROBE, characterPainter);
        tile(g, BOARD, 0, 0, 244, 194, 13, 83, 244, 194);
        if (MENU_PAPER.art() == null) {
            g.setColor(PAPER);
            g.fillRect(66, 110, 160, 150);
        }
        for (Layer note : NOTES) { note.paint(g); }
        if (titleVisible) {
            RoomTitleArt.paint(g, RoomTitleArt.X, RoomTitleArt.Y, RoomTitleArt.WIDTH, RoomTitleArt.HEIGHT, milliseconds());
        }
        if (decorations == Decorations.MAIN || decorations == Decorations.SETTINGS || decorations == Decorations.LOGIN) {
            boardDrawing(g, 0, 19, 130, 0);
        }
        if (decorations == Decorations.MAIN || decorations == Decorations.SETTINGS) { boardDrawing(g, 1, 181, 188, 2); }
        if (decorations == Decorations.ROOMS) {
            tile(g, ROOM_DOODLES, animationFrame(300, 0) * 44, 0, 44, 22, 172, 204, 44, 22);
        }
        if (decorations == Decorations.LOBBY) {
            tile(g, ROOM_DOODLES, animationFrame(300, 2) * 44, 22, 44, 22, 177, 117, 44, 22);
        }
    }

    // 메모 보드 그림의 애니메이션 프레임을 그린다.
    private static void boardDrawing(Graphics2D g, int row, int x, int y, int phase) {
        tile(g, DOODLES, animationFrame(300, phase) * 46, row * 48, 46, 48, x, y, 46, 48);
    }

    // 메뉴 애니메이션의 시간 기준을 밀리초로 반환한다.
    private static long milliseconds() { return System.nanoTime() / 1_000_000; }
    // 프레임 지속 시간과 위상으로 현재 반복 프레임을 구한다.
    private static int animationFrame(int duration, int phase) {
        return Math.floorMod(Math.floorDiv(milliseconds(), duration) + phase, 3);
    }

    // 스프라이트 시트의 지정 영역을 화면 좌표와 크기로 그린다.
    private static boolean tile(Graphics2D g, BufferedImage image, int sx, int sy, int sw, int sh,
            int x, int y, int width, int height) {
        return image != null && g.drawImage(image, x, y, x + width, y + height, sx, sy, sx + sw, sy + sh, null);
    }

    // UI 콘셉트 폴더에 있는 메뉴 이미지를 읽는다.
    private static BufferedImage image(String relative) { return readImage("ui/concepts/" + relative); }

    // 에셋 로더로 지정한 상대 경로의 이미지를 불러온다.
    private static BufferedImage readImage(String relative) {
        return RoomMenuAssets.image(relative);
    }

    // 메뉴에 사용할 한글 픽셀 글꼴을 읽는다.
    private static Font loadFont() {
        try (InputStream stream = RoomMenuAssets.open("fonts/galmuri/Galmuri11-Bold.ttf")) {
            if (stream != null) { return Font.createFont(Font.TRUETYPE_FONT, stream); }
        } catch (IOException | FontFormatException ignored) { /* Use the platform font if art is unavailable. */ }
        return new Font("Malgun Gothic", Font.PLAIN, 12);
    }

    /** 정적 메뉴 시트를 Swing 첫 장면을 만들기 전에 작업 스레드에서 디코딩한다. */
    static void preload() { }
}
