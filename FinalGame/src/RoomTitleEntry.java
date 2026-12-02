import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Rectangle2D;
import java.util.concurrent.ExecutionException;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;

/** 첫 게임 창의 유리판에서 타이틀 한 장을 실제 로그인 장면까지 옮긴다. */
final class RoomTitleEntry extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final long HOLD = 600_000_000L, TRAVEL = 850_000_000L;
    private final transient Timer timer = new Timer(16, event -> advance());
    private final transient KeyEventDispatcher keys = this::handleKey;
    private final JFrame window;
    private final transient ClientAudio audio = new ClientAudio();
    private final transient HitboxOption hitboxes = new HitboxOption();
    private RoomClientPanel menu;
    private long opened, moveAt;
    private boolean skipped;

    RoomTitleEntry(JFrame window, String host, int port, String fingerprint, String version) {
        this.window = window;
        setName("openingTitle");
        getAccessibleContext().setAccessibleName("The Binding of Boogi");
        setOpaque(false);
        setFocusable(true);
        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { skip(); }
        });
        window.getContentPane().setBackground(Color.BLACK);
        window.getContentPane().setPreferredSize(new Dimension(1120, 672));
        window.setGlassPane(this);
        setVisible(true);
        var assets = new SwingWorker<MvpSprites, Void>() {
            @Override protected MvpSprites doInBackground() {
                audio.volume.restore();
                audio.start();
                hitboxes.restore();
                RoomMenuArt.preload();
                return new MvpSprites();
            }
            @Override protected void done() {
                if (isCancelled() || !window.isDisplayable()) { return; }
                try {
                    var screen = new MvpGameScreen(System::nanoTime, true, get(), audio::play);
                    menu = new RoomClientPanel(host, port, fingerprint, screen, version, audio, hitboxes);
                    menu.showEntryTitle(false);
                    window.add(menu);
                    window.validate();
                    moveAt = Math.max(opened + HOLD, System.nanoTime());
                    if (skipped) { finish(); }
                } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                catch (ExecutionException | RuntimeException e) {
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    JOptionPane.showMessageDialog(window, "게임 화면을 열 수 없습니다. " + cause, "게임 시작 오류", JOptionPane.ERROR_MESSAGE);
                    window.dispose();
                }
            }
        };
        window.addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent e) {
                opened = System.nanoTime();
                KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keys);
                requestFocusInWindow();
                timer.start();
                assets.execute();
            }
            @Override public void windowActivated(WindowEvent e) { if (!isVisible() && menu != null) { menu.focusActiveGame(); } }
            @Override public void windowClosed(WindowEvent e) {
                audio.close();
                assets.cancel(true);
                stop();
                if (menu != null) { menu.disconnect(); }
            }
        });
    }

    private boolean handleKey(KeyEvent e) {
        if (!isShowing() || SwingUtilities.getWindowAncestor(e.getComponent()) != window) { return false; }
        if (e.getID() == KeyEvent.KEY_RELEASED && (e.getKeyCode() == KeyEvent.VK_ESCAPE || e.getKeyCode() == KeyEvent.VK_ENTER
                || e.getKeyCode() == KeyEvent.VK_SPACE)) { skip(); }
        return true;
    }

    private void skip() { skipped = true; if (menu != null) { finish(); } }
    private void stop() {
        timer.stop();
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keys);
    }
    private void finish() {
        stop();
        setVisible(false);
        menu.showEntryTitle(true);
        window.repaint();
    }
    private void advance() {
        if (menu != null && System.nanoTime() - moveAt >= TRAVEL) { finish(); }
        else { repaint(); }
    }

    static Rectangle2D.Double position(int width, int height, Rectangle target, double progress) {
        double w = Math.min(width * 0.61, height * 1.35);
        double h = w * RoomTitleArt.HEIGHT / RoomTitleArt.WIDTH;
        double t = progress * progress * progress * (progress * (progress * 6 - 15) + 10);
        double x = (width - w) * 0.5, y = (height - h) * 0.5;
        return new Rectangle2D.Double(x + (target.x - x) * t, y + (target.y - y) * t,
                w + (target.width - w) * t, h + (target.height - h) * t);
    }

    @Override protected void paintComponent(Graphics graphics) {
        long now = System.nanoTime();
        double t = menu == null ? 0 : Math.clamp((double) (now - moveAt) / TRAVEL, 0, 1);
        Rectangle target = menu == null ? new Rectangle() : menu.entryTitleBounds(this);
        var bounds = position(getWidth(), getHeight(), target, t);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            double reveal = t * t * (3 - 2 * t);
            g.setComposite(AlphaComposite.SrcOver.derive((float) (1 - reveal)));
            g.setColor(Color.BLACK); g.fillRect(0, 0, getWidth(), getHeight());
            g.setComposite(AlphaComposite.SrcOver);
            RoomTitleArt.paint(g, bounds.x, bounds.y, bounds.width, bounds.height, now / 1_000_000L);
        } finally { g.dispose(); }
    }
}
