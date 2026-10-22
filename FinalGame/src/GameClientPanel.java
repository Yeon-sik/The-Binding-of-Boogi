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
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

public final class GameClientPanel extends JPanel { // 접속·이동·채팅 입력과 서버 확정 상태 표시를 담당하는 화면
    private static final long serialVersionUID = 1L; // Swing 직렬화 호환 버전
    private static final Color BACKGROUND = new Color(15, 23, 42); // 화면 배경색
    private static final Color CARD = new Color(30, 41, 59); // 정보·채팅 영역 배경색
    private static final Color TEXT = new Color(226, 232, 240); // 기본 글자색
    private static final Color MUTED = new Color(148, 163, 184); // 보조 설명 글자색
    private static final Color SELF = new Color(45, 212, 191); // 내 플레이어 표시색
    private static final Color OTHER = new Color(251, 191, 36); // 다른 플레이어 표시색
    private static final int MAX_LOG_CHARS = 32768; // Swing 문서가 보관할 최대 UTF-16 코드 단위 수

    private final JTextField hostField = new JTextField(12); // 서버 주소 입력란
    private final JTextField portField = new JTextField(5); // 서버 포트 입력란
    private final JPasswordField joinCodeField = new JPasswordField(58); // 서버가 발급한 접속 코드를 붙여 넣는 입력란
    private final JButton connectButton = new JButton("접속"); // 서버 접속 버튼
    private final JButton disconnectButton = new JButton("연결 해제"); // 서버 연결 종료 버튼
    private final JLabel statusLabel = new JLabel("접속 대기"); // 접속 진행·오류 상태 표시
    private final JLabel identityLabel = new JLabel("내 플레이어  —"); // 서버가 배정한 내 ID 표시
    private final JLabel coordinatesLabel = new JLabel("좌표  —"); // 내 서버 확정 좌표 표시
    private final JLabel countLabel = new JLabel("접속  0명"); // 접속한 플레이어 수 표시
    private final JTextArea chatLog = new JTextArea(5, 40); // 수신 채팅과 안내 기록
    private final JTextField chatInput = new JTextField(); // 보낼 채팅 입력란
    private final JButton sendButton = new JButton("전송"); // 채팅 전송 버튼
    private final JPanel movementButtons = new JPanel(new GridLayout(2, 3, 6, 6)); // 방향 버튼을 담는 영역
    private final BoardPanel board = new BoardPanel(); // 플레이어를 그리는 공유 공간
    // 이 Map과 모든 Swing 컴포넌트는 EDT에서만 읽고 변경한다.
    private final transient Map<String, PlayerState> players = new LinkedHashMap<>(); // ID별 서버 확정 상태; EDT에서만 접근
    private transient GameClient client; // 현재 사용 중인 서버 연결
    private String localPlayerId; // 서버가 이 클라이언트에 배정한 플레이어 ID
    private boolean ready; // 초기 상태 수신을 마쳐 게임 입력이 가능한지 여부
    private int connectionVersion; // 이전 연결의 늦은 알림을 걸러내는 연결 세대 번호

    public GameClientPanel(String host, int port) { // 화면을 배치하고 접속·이동·채팅 이벤트 연결
        this(host, port, "");
    }

    public GameClientPanel(String host, int port, String joinCode) { // 서버 정보·접속 코드를 채우고 화면 이벤트 연결
        super(new BorderLayout(12, 12));
        setBackground(BACKGROUND);
        setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));
        hostField.setText(host);
        portField.setText(Integer.toString(port));
        joinCodeField.setText(joinCode);
        hostField.setName("host");
        portField.setName("port");
        joinCodeField.setName("joinCode");
        connectButton.setName("connect");
        disconnectButton.setName("disconnect");
        chatInput.setName("chatInput");
        chatLog.setName("chatLog");
        sendButton.setName("send");
        statusLabel.setName("status");

        JPanel header = new JPanel(new BorderLayout(0, 10)); // 제목·접속 상태·연결 입력을 담는 상단 영역
        header.setOpaque(false);
        JLabel title = label("NETWORK GAME", 23, TEXT); // 화면 제목
        header.add(title, BorderLayout.WEST);
        statusLabel.setForeground(SELF);
        header.add(statusLabel, BorderLayout.EAST);
        JPanel connection = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0)); // 서버 주소·포트·접속 버튼 영역
        connection.setOpaque(false);
        connection.add(label("서버", 13, MUTED));
        connection.add(hostField);
        connection.add(label("포트", 13, MUTED));
        connection.add(portField);
        connection.add(connectButton);
        connection.add(disconnectButton);
        JPanel authentication = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0)); // 접속 코드 입력과 안내를 담는 영역
        authentication.setOpaque(false);
        authentication.add(label("접속 코드", 13, MUTED));
        authentication.add(joinCodeField);
        joinCodeField.setToolTipText("서버 창에 표시된 접속 코드를 붙여 넣으세요");
        JPanel connectionFields = new JPanel(new BorderLayout(0, 8)); // 주소·포트와 접속 코드 입력을 두 줄로 배치
        connectionFields.setOpaque(false);
        connectionFields.add(connection, BorderLayout.NORTH);
        connectionFields.add(authentication, BorderLayout.SOUTH);
        header.add(connectionFields, BorderLayout.SOUTH);
        add(header, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout(12, 0)); // 공유 공간과 정보 영역을 담는 중앙 패널
        center.setOpaque(false);
        center.add(board, BorderLayout.CENTER);
        JPanel sidebar = new JPanel(new BorderLayout(0, 20)); // 플레이어 정보와 이동 버튼을 담는 우측 영역
        sidebar.setBackground(CARD);
        sidebar.setPreferredSize(new Dimension(195, 420));
        sidebar.setBorder(BorderFactory.createEmptyBorder(18, 14, 18, 14));
        JPanel information = new JPanel(new GridLayout(0, 1, 0, 12)); // ID·좌표·접속 인원 표시 영역
        information.setOpaque(false);
        for (JLabel item : new JLabel[] {identityLabel, coordinatesLabel, countLabel}) { // 배치할 플레이어 정보 라벨
            item.setForeground(TEXT);
            information.add(item);
        }
        information.add(label("<html><font color='#2dd4bf'>● 나</font>　"
                + "<font color='#fbbf24'>● 다른 플레이어</font></html>", 12, MUTED));
        sidebar.add(information, BorderLayout.NORTH);
        JPanel controls = new JPanel(new BorderLayout(0, 12)); // 이동 안내와 방향 버튼 영역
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

        JPanel chat = new JPanel(new BorderLayout(0, 8)); // 채팅 기록과 입력을 담는 하단 영역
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
        JPanel compose = new JPanel(new BorderLayout(8, 0)); // 채팅 입력란과 전송 버튼을 묶는 영역
        compose.setOpaque(false);
        compose.add(chatInput, BorderLayout.CENTER);
        compose.add(sendButton, BorderLayout.EAST);
        chat.add(compose, BorderLayout.SOUTH);
        add(chat, BorderLayout.SOUTH);

        connectButton.addActionListener(event -> connect());
        hostField.addActionListener(event -> connect());
        portField.addActionListener(event -> connect());
        joinCodeField.addActionListener(event -> connect());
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

    private static JLabel label(String text, int size, Color color) { // 글꼴 크기와 색을 적용한 라벨 생성
        JLabel label = new JLabel(text); // 지정한 문구를 표시할 라벨
        label.setFont(new Font("Malgun Gothic", Font.PLAIN, size));
        label.setForeground(color);
        return label;
    }

    private void addMoveButton(String text, String name, int dx, int dy) { // 지정한 이동량을 요청하는 방향 버튼 추가
        JButton button = new JButton(text); // 이동 요청을 실행할 버튼
        button.setName(name);
        button.addActionListener(event -> requestMove(dx, dy));
        movementButtons.add(button);
    }

    private void bindMove(String key, String action, int dx, int dy) { // 키 입력과 방향별 이동 요청 연결
        getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), action);
        getActionMap().put(action, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) { // 텍스트 입력 중이 아닐 때 키 이동 요청
                // 채팅/주소를 입력할 때 WASD와 방향키는 텍스트 입력에 사용한다.
                if (!(KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()
                        instanceof JTextComponent)) {
                    requestMove(dx, dy);
                }
            }
        });
    }

    private void connect() { // 접속 정보를 검사하고 별도 Thread에서 서버 연결
        if (client != null) {
            return;
        }
        String host = hostField.getText().trim(); // 입력란에서 읽은 서버 주소
        int port; // 입력란에서 검사·변환할 포트 번호
        try {
            port = Integer.parseInt(portField.getText().trim());
            if (host.isEmpty() || port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException e) {
            statusLabel.setText("서버 주소와 포트(1~65535)를 확인하세요");
            return;
        }
        char[] enteredCode = joinCodeField.getPassword(); // 입력란에서 가져온 접속 코드 문자 배열
        String joinCode = new String(enteredCode).trim(); // 이번 연결에 사용할 접속 코드
        java.util.Arrays.fill(enteredCode, '\0');
        try {
            NetworkSecurity.parseJoinCode(joinCode);
        } catch (IllegalArgumentException e) {
            statusLabel.setText("서버가 발급한 접속 코드를 확인하세요");
            return;
        }
        int version = ++connectionVersion; // 이번 연결의 알림만 적용하기 위한 세대 번호
        clearState();
        statusLabel.setText("서버 확인·인증 중…");
        IncomingEvents events = new IncomingEvents(version); // 이번 연결의 수신·종료 알림을 제한하여 전달하는 대기열
        client = new GameClient(host, port, joinCode, events::message, events::closed);
        events.source = client;
        GameClient connecting = client; // 접속 Thread가 사용할 이번 연결 객체
        updateControls();
        Thread connection = new Thread(() -> { // EDT를 막지 않고 서버에 접속하는 Thread
            try {
                connecting.connect();
            } catch (IOException | IllegalArgumentException e) {
                connecting.stopRunning("연결 실패: 서버 주소·접속 코드를 확인하세요");
            }
        }, "Connection");
        connection.setDaemon(true);
        connection.start();
    }

    public void disconnect() { // 연결을 닫고 화면 상태·입력 가능 여부 초기화
        ++connectionVersion; // 이전 연결이 EDT에 남긴 알림은 재접속 화면에 적용하지 않는다.
        if (client != null) {
            client.close();
            client = null;
        }
        clearState();
        statusLabel.setText("연결 해제됨");
        updateControls();
    }

    private void handleMessage(String message) { // EDT에서 서버 메시지를 해석해 상태와 화면 갱신
        String[] fields = message.split("\\|", -1); // 명령과 값으로 나눈 서버 메시지 필드
        try {
            switch (fields[0]) {
                case "WELCOME" -> {
                    if (fields.length != 2 || !validPlayerId(fields[1]) || localPlayerId != null) {
                        throw new IllegalArgumentException();
                    }
                    localPlayerId = fields[1];
                    identityLabel.setText("내 플레이어  " + localPlayerId);
                }
                case "STATE" -> {
                    if (fields.length != 4 || !validPlayerId(fields[1]) || localPlayerId == null
                            || (!players.containsKey(fields[1]) && players.size() >= GameProtocol.MAX_CLIENTS)) {
                        throw new IllegalArgumentException();
                    }
                    int x = Integer.parseInt(fields[2]); // 서버가 확정한 가로 좌표
                    int y = Integer.parseInt(fields[3]); // 서버가 확정한 세로 좌표
                    if (!GameProtocol.inBounds(x, y)) {
                        throw new IllegalArgumentException();
                    }
                    players.put(fields[1], new PlayerState(fields[1], x, y));
                    updatePlayerLabels();
                    board.repaint();
                }
                case "READY" -> {
                    if (fields.length != 1 || ready || localPlayerId == null || !players.containsKey(localPlayerId)) {
                        throw new IllegalArgumentException();
                    }
                    ready = true;
                    statusLabel.setText("연결됨 · " + localPlayerId);
                    updateControls();
                }
                case "LEFT" -> {
                    if (fields.length != 2 || !validPlayerId(fields[1]) || fields[1].equals(localPlayerId)) {
                        throw new IllegalArgumentException();
                    }
                    players.remove(fields[1]);
                    updatePlayerLabels();
                    board.repaint();
                }
                case "CHAT" -> {
                    String[] chat = message.split("\\|", 3); // 채팅 명령·발신 ID·본문
                    if (chat.length != 3 || !validPlayerId(chat[1])
                            || chat[2].codePointCount(0, chat[2].length()) > GameProtocol.MAX_CHAT_CHARS) {
                        throw new IllegalArgumentException();
                    }
                    appendChat(chat[1] + ": " + chat[2]);
                }
                case "ERROR" -> {
                    if (fields.length < 2) {
                        throw new IllegalArgumentException();
                    }
                    appendChat("[서버 거절] " + message.substring(6));
                }
                case "BYE" -> {
                    if (fields.length != 1) {
                        throw new IllegalArgumentException();
                    }
                }
                default -> throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
            if (client != null) {
                client.stopRunning("잘못된 서버 메시지로 연결 종료");
            }
        }
    }

    private void requestMove(int dx, int dy) { // 서버 확정 좌표를 기준으로 이동 요청만 전송
        PlayerState self = players.get(localPlayerId); // 마지막으로 수신한 내 플레이어 상태
        if (!ready || client == null || self == null) {
            return;
        }
        int x = Math.clamp(self.x() + dx, 0, GameProtocol.WIDTH - GameProtocol.PLAYER_SIZE); // 게임 영역 안으로 제한한 요청 가로 좌표
        int y = Math.clamp(self.y() + dy, 0, GameProtocol.HEIGHT - GameProtocol.PLAYER_SIZE); // 게임 영역 안으로 제한한 요청 세로 좌표
        if (x != self.x() || y != self.y()) {
            if (!client.send("MOVE|" + localPlayerId + "|" + x + "|" + y)) {
                statusLabel.setText("전송 대기 중입니다. 다시 시도하세요");
            }
        }
        // 좌표는 여기서 변경하지 않는다. STATE 수신 시에만 적용한다.
    }

    private void sendChat() { // 준비 상태에서 채팅 전송; 큐 등록 성공 시 입력란 비우기
        if (ready && client != null && !chatInput.getText().isEmpty()) {
            String text = chatInput.getText(); // 전송 전에 길이와 문자를 검사할 채팅 내용
            if (text.codePointCount(0, text.length()) > GameProtocol.MAX_CHAT_CHARS
                    || !NetworkSecurity.validFrame("CHAT|" + text)) {
                statusLabel.setText("채팅은 제어 문자 없이 " + GameProtocol.MAX_CHAT_CHARS + "자까지 입력하세요");
                return;
            }
            if (client.send("CHAT|" + text)) {
                chatInput.setText("");
            } else {
                statusLabel.setText("전송 대기 중입니다. 다시 시도하세요");
            }
        }
    }

    private void appendChat(String text) { // 채팅·안내를 추가하고 오래된 기록 정리
        chatLog.append(text + "\n");
        try {
            if (chatLog.getLineCount() > 300) {
                chatLog.replaceRange("", 0, chatLog.getLineStartOffset(chatLog.getLineCount() - 300));
            }
            int excess = chatLog.getDocument().getLength() - MAX_LOG_CHARS; // 기록의 UTF-16 저장 한도를 초과한 분량
            if (excess > 0) {
                chatLog.replaceRange("", 0, chatLog.getLineEndOffset(chatLog.getLineOfOffset(excess)));
            }
        } catch (javax.swing.text.BadLocationException e) {
            throw new IllegalStateException(e);
        }
        chatLog.setCaretPosition(chatLog.getDocument().getLength());
    }

    private void clearState() { // 접속 준비 여부와 플레이어 표시 상태 초기화
        ready = false;
        localPlayerId = null;
        players.clear();
        identityLabel.setText("내 플레이어  —");
        updatePlayerLabels();
        board.repaint();
    }

    private void updatePlayerLabels() { // 내 좌표와 전체 접속 인원 표시 갱신
        PlayerState self = players.get(localPlayerId); // 좌표 표시에 사용할 내 플레이어 상태
        coordinatesLabel.setText(self == null ? "좌표  —" : "좌표  " + self.x() + ", " + self.y());
        countLabel.setText("접속  " + players.size() + "명");
    }

    private void updateControls() { // 연결·준비 상태에 따라 입력란과 버튼 활성화
        connectButton.setEnabled(client == null);
        disconnectButton.setEnabled(client != null);
        hostField.setEnabled(client == null);
        portField.setEnabled(client == null);
        joinCodeField.setEnabled(client == null);
        chatInput.setEnabled(ready);
        sendButton.setEnabled(ready);
        for (java.awt.Component component : movementButtons.getComponents()) { // 활성화 여부를 바꿀 이동 영역 구성 요소
            component.setEnabled(ready);
        }
    }

    Map<String, PlayerState> playersSnapshot() { // 플레이어 상태의 수정 불가능한 사본 반환
        return Map.copyOf(players);
    }

    String localPlayerId() { // 내 플레이어 ID 반환
        return localPlayerId;
    }

    boolean isReady() { // 초기 상태 수신 완료 여부 반환
        return ready;
    }

    private static boolean validPlayerId(String id) { // 서버 플레이어 ID 형식과 길이 검사
        return id.matches("P[1-9][0-9]{0,18}");
    }

    private record UiEvent(String text, boolean closed) { } // 화면에 전달할 메시지 또는 연결 종료 알림

    private final class IncomingEvents { // 연결마다 수신 대기열과 EDT 작업 수를 제한하는 전달기
        private final int version; // 이 전달기가 속한 연결 세대
        private final BlockingQueue<UiEvent> pending = new ArrayBlockingQueue<>(256); // 화면 처리 전 보관할 최대 256개 알림
        private final AtomicBoolean scheduled = new AtomicBoolean(); // EDT 처리 작업의 중복 예약 방지
        private final AtomicBoolean ended = new AtomicBoolean(); // 종료 알림 이후 새 메시지 차단
        private GameClient source; // 수신량 초과 시 종료할 원본 연결

        IncomingEvents(int version) { // 화면 반영에 사용할 연결 세대 보관
            this.version = version;
        }

        void message(String text) { // 수신 메시지를 제한된 대기열에 등록
            if (ended.get()) {
                return;
            }
            if (!pending.offer(new UiEvent(text, false))) {
                source.stopRunning("화면 수신 대기열 초과로 연결 종료");
                return;
            }
            schedule();
        }

        void closed(String reason) { // 메시지보다 우선하여 연결 종료를 화면에 전달
            if (ended.compareAndSet(false, true)) {
                pending.clear();
                pending.offer(new UiEvent(reason, true));
                schedule();
            }
        }

        private void schedule() { // 대기 중인 EDT 작업이 없을 때만 하나 예약
            if (scheduled.compareAndSet(false, true)) {
                SwingUtilities.invokeLater(this::drain);
            }
        }

        private void drain() { // EDT에서 최대 32개씩 반영하여 화면 응답성 유지
            try {
                for (int count = 0; count < 32; count++) { // 이번 EDT 작업에서 처리한 알림 수
                    UiEvent event = pending.poll(); // 다음에 반영할 수신 또는 종료 알림
                    if (event == null) {
                        break;
                    }
                    if (version != connectionVersion || client != source) {
                        continue;
                    }
                    if (event.closed()) {
                        ++connectionVersion;
                        client = null;
                        clearState();
                        statusLabel.setText(event.text());
                        appendChat("[안내] " + event.text());
                        updateControls();
                    } else {
                        handleMessage(event.text());
                    }
                }
            } finally {
                scheduled.set(false);
                if (!pending.isEmpty()) {
                    schedule();
                }
            }
        }
    }

    private class BoardPanel extends JPanel { // 공유 공간과 플레이어를 그리는 내부 패널
        private static final long serialVersionUID = 1L; // Swing 직렬화 호환 버전

        BoardPanel() { // 게임 영역 크기와 배경 설정
            setPreferredSize(new Dimension(GameProtocol.WIDTH, GameProtocol.HEIGHT));
            setBackground(BACKGROUND);
            setName("board");
        }

        @Override
        protected void paintComponent(Graphics graphics) { // EDT에서 배경과 서버 확정 플레이어 상태 그리기
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create(); // 원본 그리기 설정을 보존하기 위한 복사본
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                double scale = Math.min((double) getWidth() / GameProtocol.WIDTH, // 게임 영역의 비율을 유지하는 확대·축소 배율
                        (double) getHeight() / GameProtocol.HEIGHT);
                g.translate((getWidth() - GameProtocol.WIDTH * scale) / 2,
                        (getHeight() - GameProtocol.HEIGHT * scale) / 2);
                g.scale(scale, scale);
                g.setPaint(new GradientPaint(0, 0, new Color(25, 46, 64),
                        GameProtocol.WIDTH, GameProtocol.HEIGHT, new Color(16, 29, 48)));
                g.fillRoundRect(0, 0, GameProtocol.WIDTH, GameProtocol.HEIGHT, 16, 16);
                g.setColor(new Color(40, 59, 77));
                for (int x = 24; x < GameProtocol.WIDTH; x += 32) { // 배경 격자 점의 가로 좌표
                    for (int y = 24; y < GameProtocol.HEIGHT; y += 32) { // 배경 격자 점의 세로 좌표
                        g.fillOval(x, y, 2, 2);
                    }
                }
                g.setFont(new Font("Malgun Gothic", Font.PLAIN, 12));
                g.setColor(MUTED);
                g.drawString("공유 공간  /  720 × 420", 18, 25);
                if (players.isEmpty()) {
                    g.drawString("서버에 접속하면 플레이어가 표시됩니다.", 240, 215);
                }
                for (PlayerState player : players.values()) { // 화면에 그릴 플레이어 상태
                    boolean self = player.playerId().equals(localPlayerId); // 현재 그리는 캐릭터가 나인지 여부
                    Color color = self ? SELF : OTHER; // 나와 다른 플레이어를 구분할 색
                    int x = player.x(); // 캐릭터를 그릴 가로 좌표
                    int y = player.y(); // 캐릭터를 그릴 세로 좌표
                    int size = GameProtocol.PLAYER_SIZE; // 캐릭터를 그릴 가로·세로 크기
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
