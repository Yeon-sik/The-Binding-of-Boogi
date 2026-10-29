import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.KeyboardFocusManager;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.text.JTextComponent;

public final class GameClientPanel extends JPanel { // 접속·이동·채팅 입력과 서버 확정 상태 표시를 담당하는 화면
    private static final long serialVersionUID = 1L; // Swing 직렬화 호환 버전
    private static final Color BACKGROUND = new Color(15, 23, 42); // 화면 배경색
    private static final Color CARD = new Color(30, 41, 59); // 정보·채팅 영역 배경색
    private static final Color TEXT = new Color(226, 232, 240); // 기본 글자색
    private static final Color MUTED = new Color(148, 163, 184); // 보조 설명 글자색
    private static final Color SELF = new Color(45, 212, 191); // 내 플레이어 표시색
    private static final int MAX_LOG_CHARS = 32768; // Swing 문서가 보관할 최대 UTF-16 코드 단위 수

    private final JTextField hostField = new JTextField(12); // 서버 주소 입력란
    private final JTextField portField = new JTextField(5); // 서버 포트 입력란
    private final JPasswordField joinCodeField = new JPasswordField(58); // 서버가 발급한 접속 코드를 붙여 넣는 입력란
    private final JButton connectButton = new JButton("접속"); // 서버 접속 버튼
    private final JButton disconnectButton = new JButton("연결 해제"); // 서버 연결 종료 버튼
    private final JButton exportDeviceButton = new JButton("기기 등록 정보 내보내기"); // 서버에 전달할 공개키 파일 저장
    private final JLabel statusLabel = new JLabel("접속 대기"); // 접속 진행·오류 상태 표시
    private final JLabel identityLabel = new JLabel("내 플레이어  —"); // 서버가 배정한 내 ID 표시
    private final JLabel coordinatesLabel = new JLabel("좌표  —"); // 내 서버 확정 좌표 표시
    private final JLabel countLabel = new JLabel("접속  0명"); // 접속한 플레이어 수 표시
    private final JLabel roundLabel = new JLabel("라운드 대기"); // 웨이브·시간 표시
    private final JLabel healthLabel = new JLabel("체력  —"); // 체력·관전 상태 표시
    private final JLabel scoreLabel = new JLabel("점수  0"); // 원장으로 검증한 개인 기록
    private final JLabel ledgerLabel = new JLabel("원장  —"); // 검증된 연속 순번과 해시 일부
    private final JButton readyButton = new JButton("준비"); // 다음 라운드 준비 전환
    private final JButton fireButton = new JButton("발사 (Space)"); // 가장 가까운 적으로 발사
    private final JButton pickupButton = new JButton("획득 (E)"); // 가까운 회복 아이템 획득
    private final transient Set<String> heldKeys = new HashSet<>(); // 누르고 있는 이동 키
    private final Timer inputTimer = new Timer(100, event -> pollControls()); // 입력 유지·해제와 반복 발사 처리
    private transient WorldSnapshot world; // 검증된 서버 전투 상태; EDT 전용
    private boolean mouseFiring; // 마우스 버튼을 누르고 있는지 여부
    private boolean spaceFiring; // 자동 조준 키를 누르고 있는지 여부
    private boolean directionSent; // 서버에 정지 입력을 보낼 필요가 있는지 여부
    private int aimX = 360; // 게임 좌표계의 마우스 조준점
    private int aimY = 210; // 게임 좌표계의 마우스 조준점
    private long lastFire; // 클라이언트의 반복 발사 간격 기준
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

    private void exportDevice() { // 공개 등록 파일을 저장하고 비밀키 작업은 화면 Thread 밖에서 처리
        String name = JOptionPane.showInputDialog(this, "서버에 표시할 기기 이름", "내 PC"); // 호스트가 알아볼 표시 이름
        if (name == null) { return; }
        JFileChooser chooser = new JFileChooser(); // 공개 파일 저장 위치 선택
        chooser.setSelectedFile(new java.io.File("my-pc.ngdevice"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) { return; }
        java.nio.file.Path path = chooser.getSelectedFile().toPath(); // 새로 만들 등록 파일 경로
        exportDeviceButton.setEnabled(false);
        Thread.ofVirtual().name("DeviceExport").start(() -> {
            String result; // 화면에 전달할 저장 결과
            try {
                DeviceRegistration device = DeviceIdentity.loadDefault().registration(name);
                device.export(path);
                result = "등록 파일을 서버 운영자에게 전달하세요.\n" + path + "\n기기 지문: " + device.id();
            } catch (IOException | GeneralSecurityException | IllegalArgumentException e) {
                result = "내보내기 실패: " + e.getMessage() + "\n기존 파일은 덮어쓰지 않습니다.";
            }
            String message = result; // EDT에 전달할 결과 사본
            SwingUtilities.invokeLater(() -> {
                exportDeviceButton.setEnabled(true);
                JOptionPane.showMessageDialog(this, message);
            });
        });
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
        readyButton.setName("readyGame");
        fireButton.setName("fire");
        pickupButton.setName("pickup");
        ledgerLabel.setName("ledgerStatus");
        healthLabel.setName("health");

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
        connection.add(exportDeviceButton);
        exportDeviceButton.setName("exportDevice");
        exportDeviceButton.addActionListener(event -> exportDevice());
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
        JPanel sidebar = new JPanel(new BorderLayout(0, 10)); // 플레이어 정보와 이동 버튼을 담는 우측 영역
        sidebar.setBackground(CARD);
        sidebar.setPreferredSize(new Dimension(225, 420));
        sidebar.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        JPanel information = new JPanel(new GridLayout(0, 1, 0, 3)); // 접속·라운드·기록 표시 영역
        information.setOpaque(false);
        for (JLabel item : new JLabel[] {identityLabel, coordinatesLabel, countLabel, roundLabel, healthLabel, scoreLabel, ledgerLabel}) { // 배치할 정보 라벨
            item.setForeground(TEXT);
            information.add(item);
        }
        information.add(label("<html><font color='#2dd4bf'>● 나</font>　"
                + "<font color='#fbbf24'>● 다른 플레이어</font></html>", 12, MUTED));
        sidebar.add(information, BorderLayout.NORTH);
        JPanel gameButtons = new JPanel(new GridLayout(3, 1, 0, 4)); // 준비·공격·획득 버튼
        gameButtons.setOpaque(false);
        gameButtons.add(readyButton); gameButtons.add(fireButton); gameButtons.add(pickupButton);
        sidebar.add(gameButtons, BorderLayout.CENTER);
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
        controls.add(label("<html>마우스 누르기: 조준·연사<br>Space: 가까운 적 자동 조준<br>E: 근처 회복 아이템 획득</html>", 12, MUTED),
                BorderLayout.SOUTH);
        sidebar.add(controls, BorderLayout.SOUTH);
        sidebar.setPreferredSize(new Dimension(225, Math.max(420, information.getPreferredSize().height
                + gameButtons.getPreferredSize().height + controls.getPreferredSize().height + 44)));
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
        bindHeldKeys();
        readyButton.addActionListener(event -> toggleReady());
        fireButton.addActionListener(event -> { requestAttack(true); board.requestFocusInWindow(); });
        pickupButton.addActionListener(event -> { requestPickup(); board.requestFocusInWindow(); });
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
                    inputTimer.start();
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
                case "WORLD" -> {
                    boolean wasRunning = world != null && world.phase().equals("RUNNING"); // 전투 시작 전환 여부
                    world = WorldSnapshot.parse(message);
                    players.clear();
                    for (WorldSnapshot.Player p : world.players()) {
                        players.put(p.id(), new PlayerState(p.id(), p.x(), p.y()));
                    }
                    updatePlayerLabels();
                    updateGameLabels();
                    updateControls();
                    board.repaint();
                    if (!wasRunning && world.phase().equals("RUNNING")
                            && !(KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof JTextComponent)) {
                        board.requestFocusInWindow();
                    }
                }
                case "LEDGER", "HEAD" -> { }
                case "EVENT" -> {
                    LedgerEntry entry = LedgerEntry.parse(message); // 수신 계층에서 이미 검증한 승인 기록
                    if (entry.type().equals("START")) { appendChat("[게임] 두 명 이상 준비 완료 · 협동 생존 시작"); }
                    if (entry.type().equals("WAVE")) { appendChat("[게임] 웨이브 " + entry.payload()); }
                    if (entry.type().equals("END")) {
                        appendChat("[결과] " + (entry.payload().startsWith("WIN") ? "승리" : "패배")
                                + " · 준비 버튼으로 다시 시작할 수 있습니다.");
                        clearHeldInput();
                    }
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
        if (!ready || client == null || self == null || !canControl()) {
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
        inputTimer.stop();
        clearHeldInput();
        world = null;
        directionSent = false;
        lastFire = 0;
        updateGameLabels();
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
        boolean running = world != null && world.phase().equals("RUNNING"); // 전투 진행 여부
        readyButton.setEnabled(ready && !running);
        fireButton.setEnabled(ready && running && canControl());
        pickupButton.setEnabled(ready && running && canControl());
        for (java.awt.Component component : movementButtons.getComponents()) { // 활성화 여부를 바꿀 이동 영역 구성 요소
            component.setEnabled(ready && canControl());
        }
    }

    private WorldSnapshot.Player self() { // 최신 상태에서 내 전투 정보 조회
        return world == null ? null : world.players().stream().filter(p -> p.id().equals(localPlayerId)).findFirst().orElse(null);
    }

    private boolean canControl() { // 로비 또는 생존 참가자인지 확인
        WorldSnapshot.Player player = self(); // 내 전투 상태
        return world == null || !world.phase().equals("RUNNING") || (player != null && player.active() && player.hp() > 0);
    }

    private void toggleReady() { // 준비 또는 준비 취소 요청
        WorldSnapshot.Player player = self(); // 서버에 확정된 준비 여부
        if (ready && client != null && player != null) { client.send("PLAY|" + localPlayerId + "|" + (player.ready() ? 0 : 1)); }
    }

    private void updateGameLabels() { // 진행·체력·점수·무결성 상태 표시
        if (world == null) {
            roundLabel.setText("라운드 대기"); healthLabel.setText("체력  —");
            scoreLabel.setText("점수  0"); ledgerLabel.setText("원장  —"); readyButton.setText("준비");
            return;
        }
        WorldSnapshot.Player player = self(); // 표시할 내 상태
        roundLabel.setText(world.phase().equals("RUNNING") ? "웨이브 " + world.wave() + "/" + GameRules.WAVES
                + " · " + (world.remaining() + 19) / 20 + "초" : world.phase().equals("LOBBY") ? "전원 준비를 기다립니다" : "게임 종료 · 재시작 가능");
        healthLabel.setText(player == null ? "체력  —" : !canControl() ? (player.active() ? "사망 · 팀원을 관전합니다" : "관전 · 다음 게임부터 참가")
                : "체력  " + player.hp() + "/" + GameRules.PLAYER_HP);
        scoreLabel.setText(player == null ? "점수  0" : "점수 " + player.score() + " · 처치 " + player.kills() + " · 획득 " + player.pickups());
        ledgerLabel.setText("원장 검증 ✓ #" + world.sequence() + " " + world.hash().substring(0, 8));
        ledgerLabel.setToolTipText("라운드 " + world.epoch() + " / SHA-256 " + world.hash());
        readyButton.setText(player != null && player.ready() ? "준비 완료 · 취소" : "준비 / 다시 시작");
    }

    private void bindHeldKeys() { // 운영체제 키 반복과 무관한 눌림·해제 입력 연결
        for (String key : new String[] {"W", "A", "S", "D", "UP", "LEFT", "DOWN", "RIGHT", "SPACE", "E"}) {
            for (boolean pressed : new boolean[] {true, false}) {
                String action = (pressed ? "hold-" : "release-") + key; // 눌림·해제별 고유 액션
                getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke((pressed ? "pressed " : "released ") + key), action);
                getActionMap().put(action, new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent event) { // 채팅 입력 중에는 게임 키 소비 방지
                        if (pressed && KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof JTextComponent) { return; }
                        if (key.equals("SPACE")) { spaceFiring = pressed; }
                        else if (key.equals("E")) {
                            if (pressed && heldKeys.add(key)) { requestPickup(); }
                            if (!pressed) { heldKeys.remove(key); }
                        } else if (pressed) { heldKeys.add(key); }
                        else { heldKeys.remove(key); }
                        if (!pressed) { sendDirection(); }
                    }
                });
            }
        }
    }

    private void clearHeldInput() { // 포커스·연결·라운드 종료 때 남아 있는 입력 해제
        heldKeys.clear(); mouseFiring = false; spaceFiring = false;
    }

    private void pollControls() { // 입력이 끊기면 서버에서도 자동 정지하도록 짧은 주기로 갱신
        java.awt.Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner(); // 현재 입력 대상
        if (focus == null || focus instanceof JTextComponent || !SwingUtilities.isDescendingFrom(focus, this) || !canControl()) {
            clearHeldInput();
        }
        sendDirection();
        if (mouseFiring || spaceFiring) { requestAttack(spaceFiring); }
    }

    private void sendDirection() { // 마지막 키 상태로 정규화된 방향만 전달
        if (!ready || client == null) { return; }
        int dx = (heldKeys.contains("D") || heldKeys.contains("RIGHT") ? 1 : 0)
                - (heldKeys.contains("A") || heldKeys.contains("LEFT") ? 1 : 0); // 가로 입력
        int dy = (heldKeys.contains("S") || heldKeys.contains("DOWN") ? 1 : 0)
                - (heldKeys.contains("W") || heldKeys.contains("UP") ? 1 : 0); // 세로 입력
        if (dx != 0 || dy != 0 || directionSent) {
            if (client.send("INPUT|" + localPlayerId + "|" + dx + "|" + dy)) { directionSent = dx != 0 || dy != 0; }
        }
    }

    private void requestAttack(boolean automatic) { // 발사 의도만 전송하며 명중·피해는 서버가 결정
        WorldSnapshot.Player player = self(); // 마지막 서버 확정 위치
        if (!ready || client == null || player == null || !canControl() || !world.phase().equals("RUNNING")) { return; }
        long now = System.nanoTime(); // 입력 반복 제한 기준 시각
        if (now - lastFire < 350_000_000L) { return; }
        int x = aimX; // 이번 조준점의 가로 좌표
        int y = aimY; // 이번 조준점의 세로 좌표
        if (automatic) {
            WorldSnapshot.Monster nearest = world.monsters().stream().min(java.util.Comparator.comparingDouble(
                    m -> Math.hypot(m.x() - player.x() - 14, m.y() - player.y() - 14))).orElse(null); // 자동 조준 대상
            if (nearest == null) { return; }
            x = nearest.x(); y = nearest.y();
        }
        if (client.send("ATTACK|" + localPlayerId + "|" + x + "|" + y)) { lastFire = now; }
    }

    private void requestPickup() { // 가장 가까운 아이템 ID의 획득 요청
        WorldSnapshot.Player player = self(); // 거리 비교에 사용할 내 위치
        if (!ready || client == null || player == null || !canControl() || !world.phase().equals("RUNNING")) { return; }
        WorldSnapshot.Item nearest = world.items().stream().min(java.util.Comparator.comparingDouble(
                i -> Math.hypot(i.x() - player.x() - 14, i.y() - player.y() - 14))).orElse(null); // 가까운 아이템
        if (nearest != null && Math.hypot(nearest.x() - player.x() - 14, nearest.y() - player.y() - 14) <= GameRules.PICKUP_DISTANCE) {
            client.send("PICKUP|" + localPlayerId + "|" + nearest.id());
        }
    }

    WorldSnapshot worldSnapshot() { return world; } // EDT에서 조회할 수 있는 읽기 전용 전투 상태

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

    private class BoardPanel extends JPanel { // 게임 좌표 변환과 입력을 연결하는 화면 영역
        private static final long serialVersionUID = 1L; // Swing 직렬화 호환 버전

        BoardPanel() { // 논리 화면 크기와 마우스 조준 연결
            setPreferredSize(new Dimension(GameProtocol.WIDTH, GameProtocol.HEIGHT));
            setBackground(BACKGROUND);
            setName("board");
            setFocusable(true);
            MouseAdapter mouse = new MouseAdapter() { // 누름·해제·조준 이동 처리
                @Override
                public void mousePressed(MouseEvent event) { // 왼쪽 버튼으로 조준 연사 시작
                    if (!SwingUtilities.isLeftMouseButton(event)) { return; }
                    requestFocusInWindow();
                    aim(event); mouseFiring = true; requestAttack(false);
                }
                @Override
                public void mouseReleased(MouseEvent event) { mouseFiring = false; } // 마우스 연사 중단
                @Override
                public void mouseDragged(MouseEvent event) { aim(event); } // 누른 채 조준점 이동
                @Override
                public void mouseMoved(MouseEvent event) { aim(event); } // 현재 조준점 갱신
            };
            addMouseListener(mouse); addMouseMotionListener(mouse);
        }

        private void aim(MouseEvent event) { // 레터박스와 확대 비율을 역변환하여 서버 좌표 계산
            double scale = Math.min((double) getWidth() / GameProtocol.WIDTH, (double) getHeight() / GameProtocol.HEIGHT); // 표시 배율
            if (scale <= 0) { return; }
            aimX = (int) Math.clamp((event.getX() - (getWidth() - GameProtocol.WIDTH * scale) / 2) / scale, 0, GameProtocol.WIDTH);
            aimY = (int) Math.clamp((event.getY() - (getHeight() - GameProtocol.HEIGHT * scale) / 2) / scale, 0, GameProtocol.HEIGHT);
        }

        @Override
        protected void paintComponent(Graphics graphics) { // 서버 상태를 변경하지 않고 전용 렌더러 호출
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create(); // 원본 그리기 상태 보존
            try {
                double scale = Math.min((double) getWidth() / GameProtocol.WIDTH, (double) getHeight() / GameProtocol.HEIGHT); // 표시 배율
                g.translate((getWidth() - GameProtocol.WIDTH * scale) / 2, (getHeight() - GameProtocol.HEIGHT * scale) / 2);
                g.scale(scale, scale);
                ArenaRenderer.paint(g, world, localPlayerId);
            } finally { g.dispose(); }
        }
    }
}
