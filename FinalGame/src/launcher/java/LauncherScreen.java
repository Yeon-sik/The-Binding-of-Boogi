import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.Graphics;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import javax.swing.JFrame;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

final class LauncherScreen extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final Color MUTED = new Color(162, 162, 162);
    private static final Color COMPLETE = new Color(181, 227, 131);
    private static final Color SKIPPED = new Color(94, 94, 94);
    private static final Color ERROR = new Color(255, 107, 107);
    private static final Font FONT = loadFont();
    private final JLabel status = new JLabel("", SwingConstants.CENTER);
    private final JTextArea error = new JTextArea();
    private final ArrayList<DevClientLauncher.Step> steps;
    private final JLabel[] labels;
    private final EnumMap<DevClientLauncher.Step, DevClientLauncher.TaskState> states =
            new EnumMap<>(DevClientLauncher.Step.class);
    private final Timer animation = new Timer(65, event -> repaint());
    private JFrame frame;
    private boolean stopped;
    private int downloadPercent = -1;

    // 런처 진행 상태를 표시할 라벨과 애니메이션을 준비한다.
    LauncherScreen() { this(DevClientLauncher.Step.values()); }

    LauncherScreen(DevClientLauncher.Step... visibleSteps) {
        super(null);
        steps = new ArrayList<>(List.of(visibleSteps));
        labels = new JLabel[steps.size()];
        setPreferredSize(new Dimension(1120, 672));
        setBackground(Color.BLACK);
        status.setForeground(Color.WHITE);
        add(status);
        for (int i = 0; i < steps.size(); i++) {
            var step = steps.get(i);
            var label = new JLabel(step.label, SwingConstants.CENTER);
            labels[i] = label;
            states.put(step, DevClientLauncher.TaskState.PENDING);
            label.setForeground(MUTED);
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
        showStep(new DevClientLauncher.Update(steps.getFirst(), DevClientLauncher.TaskState.ACTIVE, null));
    }

    // 런처 창을 열고 프레임을 반환한다.
    JFrame open() {
        frame = new JFrame("The Binding of Boogi · 게임 준비");
        var icon = LauncherScreen.class.getResource("/assets/ui/app/boogi-icon.png");
        if (icon != null) { frame.setIconImage(new ImageIcon(icon).getImage()); }
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.setContentPane(this);
        frame.pack();
        Rectangle desktop = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        frame.setSize(Math.min(desktop.width, frame.getWidth()), Math.min(desktop.height, frame.getHeight()));
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        return frame;
    }

    // Swing 이벤트 스레드에서 런처 창의 위치와 크기를 읽는다.
    Rectangle windowBounds() throws InterruptedException, ExecutionException {
        var bounds = new FutureTask<Rectangle>(frame::getBounds);
        SwingUtilities.invokeLater(bounds);
        return bounds.get();
    }

    // 런처 창을 닫는다.
    void close() { frame.dispose(); }

    // 업데이트 단계, 진행률, 오류를 화면에 반영한다.
    void showStep(DevClientLauncher.Update update) {
        var step = update.step();
        var state = update.state();
        states.put(step, state);
        JLabel label = labels[steps.indexOf(step)];
        String percent = update.downloadPercent() < 0 ? "" : " (" + update.downloadPercent() + " %)";
        if (step == DevClientLauncher.Step.DOWNLOAD) {
            downloadPercent = update.downloadPercent();
            label.setText(state == DevClientLauncher.TaskState.COMPLETE ? step.label + percent : step.label);
        }
        label.setForeground(switch (state) {
            case ACTIVE -> Color.WHITE;
            case PENDING -> MUTED;
            case SKIPPED -> SKIPPED;
            case COMPLETE -> COMPLETE;
            case FAILED -> ERROR;
        });
        String description = switch (state) {
            case ACTIVE -> "진행 중"; case PENDING -> "대기"; case SKIPPED -> "생략";
            case COMPLETE -> "완료"; case FAILED -> "오류";
        };
        description += percent;
        label.getAccessibleContext().setAccessibleDescription(description);
        label.setToolTipText(description);
        if (state == DevClientLauncher.TaskState.ACTIVE) { status.setText(step.label + " 중" + percent); }
        if (step == DevClientLauncher.Step.DOWNLOAD && state == DevClientLauncher.TaskState.COMPLETE) {
            status.setText("다운로드 완료" + percent);
            // 큐에 들어온 파일 검증 상태를 받기 전에 완료 화면을 그린다.
            paintImmediately(0, 0, getWidth(), getHeight());
        }
        if (update.problem() != null) { error.setText("오류 현상 · " + step.label + "\n" + update.problem()); }
        repaint();
    }

    // 실행 실패를 화면에 알리고 진행 애니메이션을 멈춘다.
    void failed(DevClientLauncher.Step step, String reason) {
        showStep(new DevClientLauncher.Update(step, DevClientLauncher.TaskState.FAILED, reason));
        status.setText("게임을 시작할 수 없습니다");
        stopped = true;
        animation.stop();
        repaint();
    }

    // 화면에 붙을 때 진행 애니메이션을 시작한다.
    @Override public void addNotify() { super.addNotify(); if (!stopped) { animation.start(); } }
    // 화면에서 빠질 때 진행 애니메이션을 멈춘다.
    @Override public void removeNotify() { animation.stop(); super.removeNotify(); }

    // 런처 기준 화면을 현재 창에 맞추는 배율을 구한다.
    private float scale() { return Math.min(getWidth() / 558f, getHeight() / 314f); }

    // 현재 창 크기에 맞춰 상태 라벨과 단계 목록을 배치한다.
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

    // 업데이트 단계별 진행 표시를 그린다.
    @Override protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        int gap = Math.max(2, Math.round(3 * scale())), height = Math.max(4, Math.round(6 * scale()));
        int y = getHeight() / 2 - height / 2;
        for (int i = 0; i < steps.size(); i++) {
            var step = steps.get(i);
            JLabel label = labels[i];
            int x = label.getX() + gap / 2, width = label.getWidth() - gap;
            if (width < 4) { continue; }
            g.setColor(label.getForeground());
            g.drawRect(x, y, width - 1, height - 1);
            if (states.get(step) == DevClientLauncher.TaskState.COMPLETE) { g.fillRect(x, y, width, height); }
            if (states.get(step) == DevClientLauncher.TaskState.ACTIVE && !stopped) {
                if (step == DevClientLauncher.Step.DOWNLOAD && downloadPercent >= 0) {
                    int fill = Math.round((width - 2) * downloadPercent / 100f);
                    g.fillRect(x + 1, y + 1, fill, height - 2);
                } else {
                    int block = Math.max(2, width / 4), travel = width - block;
                    double position = (1 - Math.cos(System.nanoTime() / 220_000_000.0)) / 2;
                    g.fillRect(x + (int) Math.round(position * travel), y, block, height);
                }
            }
        }
    }

    // 런처에서 쓸 픽셀 글꼴을 리소스에서 읽는다.
    private static Font loadFont() {
        try (var font = LauncherScreen.class.getResourceAsStream("/assets/fonts/galmuri/Galmuri11-Bold.ttf")) {
            if (font != null) { return Font.createFont(Font.TRUETYPE_FONT, font); }
        } catch (IOException | FontFormatException ignored) { /* Keep startup errors readable if the font is damaged. */ }
        return new Font("Malgun Gothic", Font.BOLD, 12);
    }
}
