import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.KeyboardFocusManager;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

public final class GameClientPanel extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final Color BACKGROUND = new Color(15, 23, 42);
    private static final Color CARD = new Color(30, 41, 59);
    private static final Color TEXT = new Color(226, 232, 240);
    private static final Color MUTED = new Color(148, 163, 184);
    private static final Color SELF = new Color(45, 212, 191);
    private static final Color OTHER = new Color(251, 191, 36);

    private final JTextField hostField = new JTextField(12);
    private final JTextField portField = new JTextField(5);
    private final JButton connectButton = new JButton("접속");
    private final JButton disconnectButton = new JButton("연결 해제");
    private final JLabel statusLabel = new JLabel("접속 대기");
    private final JLabel identityLabel = new JLabel("내 플레이어  —");
    private final JLabel coordinatesLabel = new JLabel("좌표  —");
    private final JLabel countLabel = new JLabel("접속  0명");
    private final JTextArea chatLog = new JTextArea(5, 40);
    private final JTextField chatInput = new JTextField();
    private final JButton sendButton = new JButton("전송");
    private final JPanel movementButtons = new JPanel(new GridLayout(2, 3, 6, 6));
    private final BoardPanel board = new BoardPanel();
    // 이 Map과 모든 Swing 컴포넌트는 EDT에서만 읽고 변경한다.
    private final transient Map<String, PlayerState> players = new LinkedHashMap<>();
    private transient GameClient client;
    private String localPlayerId;
    private boolean ready;
    private int connectionVersion;

    public GameClientPanel(String host, int port) {
        super(new BorderLayout(12, 12));
        setBackground(BACKGROUND);
        setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));
        hostField.setText(host);
        portField.setText(Integer.toString(port));
        hostField.setName("host");
        portField.setName("port");
        connectButton.setName("connect");
        disconnectButton.setName("disconnect");
        chatInput.setName("chatInput");
        chatLog.setName("chatLog");
        sendButton.setName("send");
        statusLabel.setName("status");

        JPanel header = new JPanel(new BorderLayout(0, 10));
        header.setOpaque(false);
        JLabel title = label("NETWORK GAME", 23, TEXT);
        header.add(title, BorderLayout.WEST);
        statusLabel.setForeground(SELF);
        header.add(statusLabel, BorderLayout.EAST);
        JPanel connection = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        connection.setOpaque(false);
        connection.add(label("서버", 13, MUTED));
        connection.add(hostField);
        connection.add(label("포트", 13, MUTED));
        connection.add(portField);
        connection.add(connectButton);
        connection.add(disconnectButton);
        header.add(connection, BorderLayout.SOUTH);
        add(header, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout(12, 0));
        center.setOpaque(false);
        center.add(board, BorderLayout.CENTER);
        JPanel sidebar = new JPanel(new BorderLayout(0, 20));
        sidebar.setBackground(CARD);
        sidebar.setPreferredSize(new Dimension(195, 420));
        sidebar.setBorder(BorderFactory.createEmptyBorder(18, 14, 18, 14));
        JPanel information = new JPanel(new GridLayout(0, 1, 0, 12));
        information.setOpaque(false);
        for (JLabel item : new JLabel[] {identityLabel, coordinatesLabel, countLabel}) {
            item.setForeground(TEXT);
            information.add(item);
        }
        information.add(label("<html><font color='#2dd4bf'>● 나</font>　"
                + "<font color='#fbbf24'>● 다른 플레이어</font></html>", 12, MUTED));
        sidebar.add(information, BorderLayout.NORTH);
        JPanel controls = new JPanel(new BorderLayout(0, 12));
        controls.setOpaque(false);
        controls.add(label("방향키 / WASD로 이동", 12, TEXT), BorderLayout.NORTH);
        movementButtons.setOpaque(false);
        movementButtons.add(new JLabel());
        addMoveButton("↑", "up", 0, -GameProtocol.STEP);
        movementButtons.add(new JLabel());
        addMoveButton("←", "left", -GameProtocol.STEP, 0);
        addMoveButton("↓", "down", 0, GameProtocol.STEP);
        addMoveButton("→", "right", GameProtocol.STEP, 0);
        controls.add(movementButtons, BorderLayout.CENTER);
        controls.add(label("<html>이동 요청 → 서버 확인<br>→ 모든 화면에 반영</html>", 12, MUTED),
                BorderLayout.SOUTH);
        sidebar.add(controls, BorderLayout.SOUTH);
        center.add(sidebar, BorderLayout.EAST);
        add(center, BorderLayout.CENTER);

        JPanel chat = new JPanel(new BorderLayout(0, 8));
        chat.setOpaque(false);
        chat.add(label("채팅", 14, TEXT), BorderLayout.NORTH);
        chatLog.setEditable(false);
        chatLog.setLineWrap(true);
        chatLog.setWrapStyleWord(true);
        chatLog.setBackground(CARD);
        chatLog.setForeground(TEXT);
        chatLog.setFont(new Font("Malgun Gothic", Font.PLAIN, 13));
        chatLog.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        chat.add(new JScrollPane(chatLog), BorderLayout.CENTER);
        JPanel compose = new JPanel(new BorderLayout(8, 0));
        compose.setOpaque(false);
        compose.add(chatInput, BorderLayout.CENTER);
        compose.add(sendButton, BorderLayout.EAST);
        chat.add(compose, BorderLayout.SOUTH);
        add(chat, BorderLayout.SOUTH);

        connectButton.addActionListener(event -> connect());
        hostField.addActionListener(event -> connect());
        portField.addActionListener(event -> connect());
        disconnectButton.addActionListener(event -> disconnect());
        sendButton.addActionListener(event -> sendChat());
        chatInput.addActionListener(event -> sendChat());
        bindMove("UP", "up", 0, -GameProtocol.STEP);
        bindMove("W", "up", 0, -GameProtocol.STEP);
        bindMove("LEFT", "left", -GameProtocol.STEP, 0);
        bindMove("A", "left", -GameProtocol.STEP, 0);
        bindMove("DOWN", "down", 0, GameProtocol.STEP);
        bindMove("S", "down", 0, GameProtocol.STEP);
        bindMove("RIGHT", "right", GameProtocol.STEP, 0);
        bindMove("D", "right", GameProtocol.STEP, 0);
        updateControls();
    }

    private static JLabel label(String text, int size, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(new Font("Malgun Gothic", Font.PLAIN, size));
        label.setForeground(color);
        return label;
    }

    private void addMoveButton(String text, String name, int dx, int dy) {
        JButton button = new JButton(text);
        button.setName(name);
        button.addActionListener(event -> requestMove(dx, dy));
        movementButtons.add(button);
    }

    private void bindMove(String key, String action, int dx, int dy) {
        getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), action);
        getActionMap().put(action, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                // 채팅/주소를 입력할 때 WASD와 방향키는 텍스트 입력에 사용한다.
                if (!(KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()
                        instanceof JTextComponent)) {
                    requestMove(dx, dy);
                }
            }
        });
    }

    private void connect() {
        if (client != null) {
            return;
        }
        String host = hostField.getText().trim();
        int port;
        try {
            port = Integer.parseInt(portField.getText().trim());
            if (host.isEmpty() || port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException e) {
            statusLabel.setText("서버 주소와 포트(1~65535)를 확인하세요");
            return;
        }
        int version = ++connectionVersion;
        clearState();
        statusLabel.setText("접속 중…");
        client = new GameClient(host, port,
                message -> SwingUtilities.invokeLater(() -> {
                    if (version == connectionVersion) {
                        handleMessage(message);
                    }
                }),
                reason -> SwingUtilities.invokeLater(() -> {
                    if (version == connectionVersion) {
                        client = null;
                        clearState();
                        statusLabel.setText(reason);
                        appendChat("[안내] " + reason);
                        updateControls();
                    }
                }));
        GameClient connecting = client;
        updateControls();
        Thread connection = new Thread(() -> {
            try {
                connecting.connect();
            } catch (IOException | IllegalArgumentException e) {
                connecting.stopRunning("연결 실패: " + e.getMessage());
            }
        }, "Connection");
        connection.setDaemon(true);
        connection.start();
    }

    public void disconnect() {
        ++connectionVersion; // 이전 연결이 EDT에 남긴 알림은 재접속 화면에 적용하지 않는다.
        if (client != null) {
            client.close();
            client = null;
        }
        clearState();
        statusLabel.setText("연결 해제됨");
        updateControls();
    }

    private void handleMessage(String message) {
        String[] fields = message.split("\\|", -1);
        try {
            switch (fields[0]) {
                case "WELCOME" -> {
                    if (fields.length != 2 || !fields[1].matches("P[1-9][0-9]*")) {
                        throw new IllegalArgumentException();
                    }
                    localPlayerId = fields[1];
                    identityLabel.setText("내 플레이어  " + localPlayerId);
                }
                case "STATE" -> {
                    if (fields.length != 4 || !fields[1].matches("P[1-9][0-9]*")) {
                        throw new IllegalArgumentException();
                    }
                    int x = Integer.parseInt(fields[2]);
                    int y = Integer.parseInt(fields[3]);
                    if (!GameProtocol.inBounds(x, y)) {
                        throw new IllegalArgumentException();
                    }
                    players.put(fields[1], new PlayerState(fields[1], x, y));
                    updatePlayerLabels();
                    board.repaint();
                }
                case "READY" -> {
                    if (fields.length != 1 || localPlayerId == null || !players.containsKey(localPlayerId)) {
                        throw new IllegalArgumentException();
                    }
                    ready = true;
                    statusLabel.setText("연결됨 · " + localPlayerId);
                    updateControls();
                }
                case "LEFT" -> {
                    if (fields.length != 2) {
                        throw new IllegalArgumentException();
                    }
                    players.remove(fields[1]);
                    updatePlayerLabels();
                    board.repaint();
                }
                case "CHAT" -> {
                    String[] chat = message.split("\\|", 3);
                    if (chat.length != 3) {
                        throw new IllegalArgumentException();
                    }
                    appendChat(chat[1] + ": " + chat[2]);
                }
                case "ERROR" -> appendChat("[서버 거절] " + message.substring(6));
                case "BYE" -> { /* ClientReceiver가 연결을 닫고 종료 알림을 전달한다. */ }
                default -> appendChat("[알 수 없는 메시지] " + message);
            }
        } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
            appendChat("[잘못된 서버 메시지] " + message);
        }
    }

    private void requestMove(int dx, int dy) {
        PlayerState self = players.get(localPlayerId);
        if (!ready || client == null || self == null) {
            return;
        }
        int x = Math.clamp(self.x() + dx, 0, GameProtocol.WIDTH - GameProtocol.PLAYER_SIZE);
        int y = Math.clamp(self.y() + dy, 0, GameProtocol.HEIGHT - GameProtocol.PLAYER_SIZE);
        if (x != self.x() || y != self.y()) {
            if (!client.send("MOVE|" + localPlayerId + "|" + x + "|" + y)) {
                statusLabel.setText("전송 대기 중입니다. 다시 시도하세요");
            }
        }
        // 좌표는 여기서 변경하지 않는다. STATE 수신 시에만 적용한다.
    }

    private void sendChat() {
        if (ready && client != null && !chatInput.getText().isEmpty()) {
            if (client.send("CHAT|" + chatInput.getText())) {
                chatInput.setText("");
            } else {
                statusLabel.setText("전송 대기 중입니다. 다시 시도하세요");
            }
        }
    }

    private void appendChat(String text) {
        chatLog.append(text + "\n");
        if (chatLog.getLineCount() > 300) {
            try {
                chatLog.replaceRange("", 0, chatLog.getLineEndOffset(50));
            } catch (javax.swing.text.BadLocationException e) {
                throw new IllegalStateException(e);
            }
        }
        chatLog.setCaretPosition(chatLog.getDocument().getLength());
    }

    private void clearState() {
        ready = false;
        localPlayerId = null;
        players.clear();
        identityLabel.setText("내 플레이어  —");
        updatePlayerLabels();
        board.repaint();
    }

    private void updatePlayerLabels() {
        PlayerState self = players.get(localPlayerId);
        coordinatesLabel.setText(self == null ? "좌표  —" : "좌표  " + self.x() + ", " + self.y());
        countLabel.setText("접속  " + players.size() + "명");
    }

    private void updateControls() {
        connectButton.setEnabled(client == null);
        disconnectButton.setEnabled(client != null);
        hostField.setEnabled(client == null);
        portField.setEnabled(client == null);
        chatInput.setEnabled(ready);
        sendButton.setEnabled(ready);
        for (java.awt.Component component : movementButtons.getComponents()) {
            component.setEnabled(ready);
        }
    }

    Map<String, PlayerState> playersSnapshot() {
        return Map.copyOf(players);
    }

    String localPlayerId() {
        return localPlayerId;
    }

    boolean isReady() {
        return ready;
    }

    private class BoardPanel extends JPanel {
        private static final long serialVersionUID = 1L;

        BoardPanel() {
            setPreferredSize(new Dimension(GameProtocol.WIDTH, GameProtocol.HEIGHT));
            setBackground(BACKGROUND);
            setName("board");
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                double scale = Math.min((double) getWidth() / GameProtocol.WIDTH,
                        (double) getHeight() / GameProtocol.HEIGHT);
                g.translate((getWidth() - GameProtocol.WIDTH * scale) / 2,
                        (getHeight() - GameProtocol.HEIGHT * scale) / 2);
                g.scale(scale, scale);
                g.setPaint(new GradientPaint(0, 0, new Color(25, 46, 64),
                        GameProtocol.WIDTH, GameProtocol.HEIGHT, new Color(16, 29, 48)));
                g.fillRoundRect(0, 0, GameProtocol.WIDTH, GameProtocol.HEIGHT, 16, 16);
                g.setColor(new Color(40, 59, 77));
                for (int x = 24; x < GameProtocol.WIDTH; x += 32) {
                    for (int y = 24; y < GameProtocol.HEIGHT; y += 32) {
                        g.fillOval(x, y, 2, 2);
                    }
                }
                g.setFont(new Font("Malgun Gothic", Font.PLAIN, 12));
                g.setColor(MUTED);
                g.drawString("공유 공간  /  720 × 420", 18, 25);
                if (players.isEmpty()) {
                    g.drawString("서버에 접속하면 플레이어가 표시됩니다.", 240, 215);
                }
                for (PlayerState player : players.values()) {
                    boolean self = player.playerId().equals(localPlayerId);
                    Color color = self ? SELF : OTHER;
                    int x = player.x();
                    int y = player.y();
                    int size = GameProtocol.PLAYER_SIZE;
                    if (self) {
                        g.setColor(new Color(45, 212, 191, 45));
                        g.fillOval(x - 7, y - 7, size + 14, size + 14);
                    }
                    g.setColor(color);
                    g.fillRoundRect(x, y, size, size, 10, 10);
                    g.setColor(BACKGROUND);
                    g.fillOval(x + 7, y + 8, 4, 5);
                    g.fillOval(x + 17, y + 8, 4, 5);
                    g.setStroke(new BasicStroke(2));
                    g.drawLine(x + 10, y + 20, x + 18, y + 20);
                    g.setColor(color);
                    g.drawString(player.playerId() + (self ? " · 나" : ""),
                            x, y > 30 ? y - 12 : y + size + 18);
                }
            } finally {
                g.dispose();
            }
        }
    }
}
