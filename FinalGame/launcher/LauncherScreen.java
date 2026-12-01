import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.Graphics;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.io.IOException;
import java.util.EnumSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

final class LauncherScreen extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final Color MUTED = new Color(162, 162, 162);
    private static final Color ERROR = new Color(255, 107, 107);
    private static final Font FONT = loadFont();
    private final JLabel status = new JLabel("", SwingConstants.CENTER);
    private final JTextArea error = new JTextArea();
    private final JLabel[] labels = new JLabel[DevClientLauncher.Step.values().length];
    private final EnumSet<DevClientLauncher.Step> visited = EnumSet.noneOf(DevClientLauncher.Step.class);
    private final EnumSet<DevClientLauncher.Step> failedSteps = EnumSet.noneOf(DevClientLauncher.Step.class);
    private final Timer animation = new Timer(65, event -> repaint());
    private DevClientLauncher.Step active;
    private JFrame frame;
    private boolean stopped;

    LauncherScreen() {
        super(null);
        setPreferredSize(new Dimension(1120, 672));
        setBackground(Color.BLACK);
        status.setForeground(Color.WHITE);
        add(status);
        for (var step : DevClientLauncher.Step.values()) {
            var label = new JLabel(step.label, SwingConstants.CENTER);
            labels[step.ordinal()] = label;
            add(label);
        }
        error.setEditable(false);
        error.setFocusable(false);
        error.setOpaque(false);
        error.setForeground(ERROR);
        error.setLineWrap(true);
        error.setWrapStyleWord(true);
        error.getAccessibleContext().setAccessibleName("오류 현상");
        add(error);
        showStep(DevClientLauncher.Step.CHECK, null);
    }

    JFrame open() {
        frame = new JFrame("The Binding of Boogi · 게임 준비");
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.setContentPane(this);
        frame.pack();
        Rectangle desktop = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        frame.setSize(Math.min(desktop.width, frame.getWidth()), Math.min(desktop.height, frame.getHeight()));
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        return frame;
    }

    Rectangle windowBounds() throws InterruptedException, ExecutionException {
        var bounds = new FutureTask<Rectangle>(frame::getBounds);
        SwingUtilities.invokeLater(bounds);
        return bounds.get();
    }

    void close() { frame.dispose(); }

    void showStep(DevClientLauncher.Step step, String problem) {
        active = step;
        visited.add(step);
        status.setText(step.label + " 중");
        if (problem == null) { failedSteps.remove(step); }
        else {
            failedSteps.add(step);
            error.setText("오류 현상 · " + step.label + "\n" + problem);
        }
        for (var item : DevClientLauncher.Step.values()) {
            labels[item.ordinal()].setForeground(visited.contains(item) ? Color.WHITE : MUTED);
        }
        repaint();
    }

    void failed(DevClientLauncher.Step step, String reason) {
        showStep(step, reason);
        status.setText("게임을 시작할 수 없습니다");
        stopped = true;
        animation.stop();
        repaint();
    }

    @Override public void addNotify() { super.addNotify(); if (!stopped) { animation.start(); } }
    @Override public void removeNotify() { animation.stop(); super.removeNotify(); }

    private float scale() { return Math.min(getWidth() / 558f, getHeight() / 314f); }

    @Override public void doLayout() {
        float scale = scale();
        int width = Math.round(342 * scale), left = (getWidth() - width) / 2, mid = getHeight() / 2;
        status.setFont(FONT.deriveFont(Math.max(12, Math.round(16 * scale)) * 1f));
        status.setBounds(left, mid - Math.round(44 * scale), width, Math.round(28 * scale));
        for (int i = 0; i < labels.length; i++) {
            labels[i].setFont(FONT.deriveFont(Math.max(9, Math.round(8 * scale)) * 1f));
            labels[i].setBounds(left + i * width / labels.length, mid + Math.round(9 * scale),
                    width / labels.length, Math.round(18 * scale));
        }
        error.setFont(FONT.deriveFont(Math.max(11, Math.round(9 * scale)) * 1f));
        int y = mid + Math.round(38 * scale);
        error.setBounds(left, y, width, Math.max(0, getHeight() - y));
    }

    @Override protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        int gap = Math.max(2, Math.round(3 * scale())), height = Math.max(4, Math.round(6 * scale()));
        int y = getHeight() / 2 - height / 2;
        for (var step : DevClientLauncher.Step.values()) {
            JLabel label = labels[step.ordinal()];
            int x = label.getX() + gap / 2, width = label.getWidth() - gap;
            if (width < 4) { continue; }
            g.setColor(visited.contains(step) ? Color.WHITE : MUTED);
            g.drawRect(x, y, width - 1, height - 1);
            if (step != active && visited.contains(step) && !failedSteps.contains(step)) { g.fillRect(x, y, width, height); }
            if (step == active && !stopped && !failedSteps.contains(step)) {
                int block = Math.max(2, width / 4), travel = width - block;
                double position = (1 - Math.cos(System.nanoTime() / 220_000_000.0)) / 2;
                g.fillRect(x + (int) Math.round(position * travel), y, block, height);
            }
        }
    }

    private static Font loadFont() {
        try (var font = LauncherScreen.class.getResourceAsStream("/assets/fonts/galmuri/Galmuri11-Bold.ttf")) {
            if (font != null) { return Font.createFont(Font.TRUETYPE_FONT, font); }
        } catch (IOException | FontFormatException ignored) { /* Keep startup errors readable if the font is damaged. */ }
        return new Font("Malgun Gothic", Font.BOLD, 12);
    }
}
