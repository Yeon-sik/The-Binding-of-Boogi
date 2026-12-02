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
    private static final BufferedImage BUTTONS = image("buttons-v1/icon-motion/button-base-sheet.png");
    private static final BufferedImage STATIC_BUTTONS = image("buttons-v1/button-sheet.png");
    private static final BufferedImage ICONS = image("buttons-v1/icon-motion/icon-sheet.png");
    private static final BufferedImage DARK_ICONS = tint(ICONS, new Color(0x252B3F));
    private static final BufferedImage LIGHT_ICONS = tint(ICONS, CREAM);
    private static final BufferedImage PRESSED_ICONS = tint(ICONS, new Color(0xF2D7BB));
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

        LampAnimation(long now, RandomGenerator random) {
            this.random = random;
            changedAt = now - DIM_NANOS;
        }

        void setOn(boolean on, long now) {
            if (this.on == on) { return; }
            this.on = on;
            changedAt = now;
            if (on) { scheduleFlicker(now); }
        }

        Lamp frame(long now) {
            if (now - changedAt < DIM_NANOS) { return Lamp.DIM; }
            if (!on) { return Lamp.OFF; }
            long flickerAge = now - nextFlickerAt;
            if (flickerAge >= FLICKER_NANOS) { scheduleFlicker(now); }
            return flickerAge >= 0 && flickerAge < FLICKER_NANOS ? Lamp.DIM : Lamp.ON;
        }

        private void scheduleFlicker(long now) {
            nextFlickerAt = now + random.nextLong(5_000, 11_001) * 1_000_000L;
        }
    }

    private enum ButtonAtlas { ANIMATED, STATIC, POPUP }

    private record Layer(BufferedImage art, int x, int y) {
        Layer(String relative, int x, int y) { this(image(relative), x, y); }
        void paint(Graphics2D g) {
            if (art != null) { g.drawImage(art, x, y, null); }
        }
        void paint(Graphics2D g, int opacity) {
            if (art == null || opacity == 0) { return; }
            var composite = g.getComposite();
            g.setComposite(AlphaComposite.SrcOver.derive(opacity / 255f));
            try { paint(g); }
            finally { g.setComposite(composite); }
        }
    }

    private static BoogiMenuArt loadBoogi() {
        BufferedImage sprite = readImage("sprites/pixel-grid-v2/boogi-idle-64.png");
        return sprite != null && sprite.getWidth() == 64 && sprite.getHeight() == 64 ? new BoogiMenuArt(sprite) : null;
    }

    private static Layer note(String name, int x, int y) { return new Layer(SCENE + "notes/" + name + ".png", x, y); }

    enum Button {
        CREATE(0, 134, 23, 5, 0), ROOMS(1, 134, 23, 5, 2), SETTINGS(2, 96, 20, 4, 1),
        EXIT(3, 96, 20, 4, 1), LOGIN(4, 134, 20, 4, 1), SIGNUP(5, 92, 18, 3, 0),
        DISCONNECT(ButtonAtlas.STATIC, 6, 134, 23, -1, 0),
        SETTINGS_BACK(ButtonAtlas.STATIC, 7, 96, 20, -1, 0),
        AUTH_SETTINGS(ButtonAtlas.STATIC, 8, 40, 18, -1, 0),
        BACK(2, 52, 20), JOIN(3, 82, 20), LEAVE(4, 52, 20), READY(5, 82, 20),
        CANCEL_READY(6, 82, 20), REFRESH(8, 56, 17);

        private final ButtonAtlas atlas;
        private final int row;
        private final int width;
        private final int height;
        private final int iconY;
        private final int phase;

        Button(ButtonAtlas atlas, int row, int width, int height, int iconY, int phase) {
            this.atlas = atlas;
            this.row = row;
            this.width = width;
            this.height = height;
            this.iconY = iconY;
            this.phase = phase;
        }

        Button(int row, int width, int height, int iconY, int phase) {
            this(ButtonAtlas.ANIMATED, row, width, height, iconY, phase);
        }

        Button(int row, int width, int height) { this(ButtonAtlas.POPUP, row, width, height, -1, 0); }
    }

    static final class PaperPage extends JPanel {
        private static final long serialVersionUID = 1L;
        private record Placement(JComponent component, Rectangle bounds, Font font) { }
        private final transient List<Placement> controls = new ArrayList<>();
        private final Decorations decorations;
        private boolean titleVisible = true;
        private final transient Supplier<Lamp> lamp;
        private final transient Predicate<Graphics2D> characterPainter;

        PaperPage(Decorations decorations, Supplier<Lamp> lamp, Predicate<Graphics2D> characterPainter) {
            super(null);
            this.decorations = decorations;
            this.lamp = lamp;
            this.characterPainter = characterPainter;
            setBackground(BACKGROUND);
        }

        void place(JComponent component, int x, int y, int width, int height) {
            controls.add(new Placement(component, new Rectangle(x, y, width, height), component.getFont()));
            add(component);
        }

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

        private Rectangle viewport() {
            double scale = Math.min(getWidth() / (double) SCENE_WIDTH, getHeight() / (double) SCENE_HEIGHT);
            int width = (int) Math.round(SCENE_WIDTH * scale);
            int height = (int) Math.round(SCENE_HEIGHT * scale);
            return new Rectangle((getWidth() - width) / 2, (getHeight() - height) / 2, width, height);
        }

        Rectangle titleBounds() {
            Rectangle scene = viewport();
            double sx = scene.width / (double) SCENE_WIDTH, sy = scene.height / (double) SCENE_HEIGHT;
            return new Rectangle(scene.x + (int) Math.round(RoomTitleArt.X * sx), scene.y + (int) Math.round(RoomTitleArt.Y * sy),
                    (int) Math.round(RoomTitleArt.WIDTH * sx), (int) Math.round(RoomTitleArt.HEIGHT * sy));
        }

        void showTitle(boolean visible) { titleVisible = visible; repaint(); }

        private BoogiMenuArt.Gaze gaze(Rectangle canvas) {
            Point mouse = isShowing() ? getMousePosition(true) : null;
            if (mouse == null || canvas.isEmpty()) { return BoogiMenuArt.FORWARD; }
            double sceneX = (mouse.x - canvas.x) * (double) SCENE_WIDTH / canvas.width;
            double sceneY = (mouse.y - canvas.y) * (double) SCENE_HEIGHT / canvas.height;
            return BoogiMenuArt.lookAt(sceneX, sceneY);
        }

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
        private final boolean primary;
        private Button art;
        private boolean mousePress;

        MenuButton(String text, String name, boolean primary, Button art) {
            super(text);
            this.primary = primary;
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

        void setArt(Button value) {
            if (art != value) { art = value; repaint(); }
        }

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

        @Override protected void processMouseMotionEvent(MouseEvent event) {
            if (mousePress && event.getID() == MouseEvent.MOUSE_DRAGGED && !contains(event.getPoint())) {
                cancelMousePress();
            }
            super.processMouseMotionEvent(event);
        }

        @Override protected void processFocusEvent(FocusEvent event) {
            if (event.getID() == FocusEvent.FOCUS_LOST) { cancelMousePress(); }
            super.processFocusEvent(event);
        }

        private void cancelMousePress() {
            if (mousePress) {
                mousePress = false;
                getModel().setArmed(false);
                getModel().setPressed(false);
            }
            getModel().setRollover(false);
        }

        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = pixelGraphics(graphics);
            try {
                int state = getModel().isPressed() && getModel().isArmed() ? 2 : getModel().isRollover() ? 1 : 0;
                if (!isEnabled()) { g.setComposite(AlphaComposite.SrcOver.derive(0.55f)); }
                if (art == null) {
                    if (!paintLabeledButton(g, state)) { paintTextButton(g, state); }
                } else if (!paintButton(g, state)) {
                    paintTextButton(g, state);
                }
                if (state == 0 && (isFocusOwner() || isSelected())) {
                    g.setColor(primary ? CREAM : WINE);
                    g.drawRect(4, 4, getWidth() - 9, getHeight() - 9);
                }
            } finally { g.dispose(); }
        }

        private boolean paintButton(Graphics2D g, int state) {
            BufferedImage sheet = switch (art.atlas) {
                case ANIMATED -> BUTTONS;
                case STATIC -> STATIC_BUTTONS;
                case POPUP -> POPUPS;
            };
            boolean popup = art.atlas == ButtonAtlas.POPUP;
            int sx = 2 + state * (popup ? 144 : 140);
            int sy = 2 + art.row * (popup ? 70 : 28);
            if (!tile(g, sheet, sx, sy, art.width, art.height, 0, 0, getWidth(), getHeight())) { return false; }
            if (art.atlas == ButtonAtlas.ANIMATED) {
                int frame = animationFrame(280, art.phase);
                BufferedImage icons = state == 2 ? PRESSED_ICONS : primary || state == 1 ? LIGHT_ICONS : DARK_ICONS;
                double scaleX = getWidth() / (double) art.width;
                double scaleY = getHeight() / (double) art.height;
                int y = art.iconY + (state == 2 ? 1 : 0);
                tile(g, icons, 1 + frame * 13, 1 + art.row * 13, 11, 11,
                        (int) Math.round(7 * scaleX), (int) Math.round(y * scaleY),
                        (int) Math.round(11 * scaleX), (int) Math.round(11 * scaleY));
            }
            return true;
        }

        private boolean paintLabeledButton(Graphics2D g, int state) {
            if (POPUPS == null || getWidth() < 3 || getHeight() < 3) { return false; }
            Button frame = primary ? Button.READY : Button.BACK;
            int sx = 2 + state * 144;
            int sy = 2 + frame.row * 70;
            int edge = Math.min((getWidth() - 1) / 2, Math.max(1, 4 * getHeight() / frame.height));
            // The outer four columns and an interior column avoid the atlas label and focus marker.
            tile(g, POPUPS, sx, sy, 4, frame.height, 0, 0, edge, getHeight());
            tile(g, POPUPS, sx + 5, sy, 1, frame.height, edge, 0, getWidth() - 2 * edge, getHeight());
            tile(g, POPUPS, sx + frame.width - 4, sy, 4, frame.height, getWidth() - edge, 0, edge, getHeight());
            paintCaption(g, primary || state != 0 ? CREAM : INK, state == 2 ? Math.max(1, getHeight() / frame.height) : 0);
            return true;
        }

        private void paintTextButton(Graphics2D g, int state) {
            boolean dark = primary || state != 0;
            g.setColor(dark ? (state == 2 ? WINE.darker() : WINE) : PAPER);
            g.fillRect(1, 1, getWidth() - 2, getHeight() - 2);
            g.setColor(dark ? CREAM : MUTED);
            g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
            paintCaption(g, dark ? CREAM : INK, 0);
        }

        private void paintCaption(Graphics2D g, Color color, int offset) {
            g.setColor(color);
            g.setFont(getFont());
            var metrics = g.getFontMetrics();
            g.drawString(getText(), (getWidth() - metrics.stringWidth(getText())) / 2,
                    (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent() + offset);
        }
    }

    static void roomRow(Graphics2D g, int state, Rectangle bounds) {
        if (!tile(g, POPUPS, 2 + state * 144, 2, 140, 22, bounds.x, bounds.y, bounds.width, bounds.height)) {
            g.setColor(state == 1 ? PAPER.brighter() : PAPER);
            g.fill(bounds);
        }
    }

    static void playerSlot(Graphics2D g, int state, int width, int height, boolean showPortrait) {
        if (!tile(g, POPUPS, 2 + state * 144, 72, 67, 66, 0, 0, width, height)) {
            g.setColor(state == 1 ? new Color(0xC8C7A7) : PAPER);
            g.fillRect(0, 0, width, height);
        }
        if (showPortrait && state != 2) {
            tile(g, POPUPS, 2, 492, 41, 35, 13 * width / 67, 16 * height / 66,
                    41 * width / 67, 35 * height / 66);
        }
    }

    static Graphics2D pixelGraphics(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        return g;
    }

    /** 암전 에셋의 순서대로 배경, 조명, 그림자, 부기, 전등을 합성한다. */
    static void paintDungeon(Graphics2D g, Lamp lamp, BoogiMenuArt.Gaze gaze) {
        paintDungeon(g, lamp, gaze, true, null);
    }

    static void paintOutfitShadow(Graphics2D g, Lamp lamp, int center, float amount) {
        if (amount <= 0f) { return; }
        Graphics2D shadow = (Graphics2D) g.create();
        try {
            shadow.translate(center - BoogiMenuArt.CENTER_X, 0);
            BOOGI_SHADOW.paint(shadow, Math.round(lamp.shadowOpacity * amount));
        } finally { shadow.dispose(); }
    }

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

    private static void boardDrawing(Graphics2D g, int row, int x, int y, int phase) {
        tile(g, DOODLES, animationFrame(300, phase) * 46, row * 48, 46, 48, x, y, 46, 48);
    }

    private static long milliseconds() { return System.nanoTime() / 1_000_000; }
    private static int animationFrame(int duration, int phase) {
        return Math.floorMod(Math.floorDiv(milliseconds(), duration) + phase, 3);
    }

    private static boolean tile(Graphics2D g, BufferedImage image, int sx, int sy, int sw, int sh,
            int x, int y, int width, int height) {
        return image != null && g.drawImage(image, x, y, x + width, y + height, sx, sy, sx + sw, sy + sh, null);
    }

    private static BufferedImage tint(BufferedImage source, Color color) {
        if (source == null) { return null; }
        BufferedImage result = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = result.createGraphics();
        try {
            g.drawImage(source, 0, 0, null);
            g.setComposite(AlphaComposite.SrcIn);
            g.setColor(color);
            g.fillRect(0, 0, result.getWidth(), result.getHeight());
        } finally { g.dispose(); }
        return result;
    }

    private static BufferedImage image(String relative) { return readImage("ui/concepts/" + relative); }

    private static BufferedImage readImage(String relative) {
        return RoomMenuAssets.image(relative);
    }

    private static Font loadFont() {
        try (InputStream stream = RoomMenuAssets.open("fonts/galmuri/Galmuri11-Bold.ttf")) {
            if (stream != null) { return Font.createFont(Font.TRUETYPE_FONT, stream); }
        } catch (IOException | FontFormatException ignored) { /* Use the platform font if art is unavailable. */ }
        return new Font("Malgun Gothic", Font.PLAIN, 12);
    }

    /** 정적 메뉴 시트를 Swing 첫 장면을 만들기 전에 작업 스레드에서 디코딩한다. */
    static void preload() { }
}
