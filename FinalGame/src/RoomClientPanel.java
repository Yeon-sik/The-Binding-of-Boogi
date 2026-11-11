import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/** 로그인 → 방 찾기·생성 → 대기실. 서버 확정 상태만 표시한다. */
public final class RoomClientPanel extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final Color BACKGROUND = new Color(15, 23, 42);
    private static final Color SURFACE = new Color(30, 41, 59);
    private static final Color TEXT = new Color(226, 232, 240);
    private static final Color MUTED = new Color(166, 181, 202);
    private static final Color ACCENT = new Color(45, 212, 191);
    private static final Color ERROR = new Color(253, 164, 175);
    private static final Font BODY = new Font("Malgun Gothic", Font.PLAIN, 14);

    private final transient RoomClientSession session;
    private final transient GameScreen gameScreen;
    private final String fingerprint;
    private final CardLayout pages = new CardLayout();
    private final JPanel content = new JPanel(pages);
    private final JPanel gamePage = transparent(new BorderLayout(0, 12));
    private final JLabel heading = label("서버 연결", 27, TEXT);
    private final JLabel connectionLabel = label("", 13, MUTED);
    private final JTextArea status = description("", TEXT);
    private final JTextField hostField = field("serverHost", 24);
    private final JTextField portField = field("serverPort", 6);
    private final JButton connectButton = button("연결", "connect", true);
    private final JButton disconnectButton = button("연결 종료", "disconnect", false);
    private final JTextField usernameField = field("username", 24);
    private final JPasswordField passwordField = new JPasswordField(24);
    private final JButton loginButton = button("로그인", "login", true);
    private final JButton signupButton = button("회원가입", "signup", false);
    private final JTextField searchField = field("roomSearch", 22);
    private final JTextField roomNameField = field("roomName", 24);
    private final JButton refreshButton = button("새로고침", "refreshRooms", false);
    private final JButton createButton = button("방 만들기", "createRoom", false);
    private final JButton joinButton = button("선택한 방 입장", "joinRoom", true);
    private final RoomTableModel roomModel = new RoomTableModel();
    private final JTable roomTable = new JTable(roomModel);
    private final JLabel roomCount = label("", 13, MUTED);
    private final JLabel emptyRooms = label("", 14, MUTED);
    private final JLabel lobbyTitle = label("", 23, TEXT);
    private final JLabel lobbyCount = label("", 16, ACCENT);
    private final JLabel[] memberLabels = {label("", 17, TEXT), label("", 17, TEXT)};
    private final JLabel[] readyLabels = {label("", 15, MUTED), label("", 15, MUTED)};
    private final JLabel gameStatus = label("", 17, TEXT);
    private final JTextArea lobbyHint = description("", MUTED);
    private final JButton readyButton = button("준비", "ready", true);
    private final JButton leaveButton = button("방 나가기", "leaveRoom", false);
    private final JButton leaveGameButton = button("방 나가기", "leaveGame", false);
    private transient RoomClientSession.View current;
    private String screenRoom;
    private transient LobbySnapshot screenLobby;
    private transient VerifiedSnapshot screenGame;

    public RoomClientPanel(String host, int port, String fingerprint) { this(host, port, fingerprint, null); }

    public RoomClientPanel(String host, int port, String fingerprint, GameScreen gameScreen) {
        super(new BorderLayout(0, 22));
        this.fingerprint = fingerprint == null ? "" : fingerprint.strip();
        this.gameScreen = gameScreen;
        session = new RoomClientSession(this::render);
        setBackground(BACKGROUND);
        setBorder(BorderFactory.createEmptyBorder(28, 32, 24, 32));
        setPreferredSize(new Dimension(980, 720));
        hostField.setText(host);
        portField.setText(Integer.toString(port));
        passwordField.setName("password");
        styleField(passwordField);
        status.setName("status");
        status.getAccessibleContext().setAccessibleName("연결 및 요청 상태");
        roomTable.setName("roomTable");
        roomTable.getAccessibleContext().setAccessibleName("입장 가능한 방 목록");
        lobbyTitle.setName("lobbyTitle");
        lobbyCount.setName("lobbyCount");
        gameStatus.setName("gameStatus");

        JPanel header = transparent(new BorderLayout(16, 16));
        JPanel identity = transparent(new BorderLayout(0, 10));
        identity.add(label("NETWORK GAME", 15, ACCENT), BorderLayout.WEST);
        identity.add(connectionLabel, BorderLayout.EAST);
        header.add(identity, BorderLayout.NORTH);
        header.add(heading, BorderLayout.CENTER);
        header.add(disconnectButton, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        content.setOpaque(false);
        content.add(connectionPage(), "connection");
        content.add(authPage(), "auth");
        content.add(roomsPage(), "rooms");
        content.add(lobbyPage(), "lobby");
        if (gameScreen != null) {
            gamePage.add(gameScreen.component(), BorderLayout.CENTER);
            gamePage.add(actions(leaveGameButton), BorderLayout.SOUTH);
            content.add(gamePage, "game");
        }
        add(content, BorderLayout.CENTER);
        status.setRows(2);
        add(status, BorderLayout.SOUTH);

        connectButton.addActionListener(event -> connect());
        hostField.addActionListener(event -> portField.requestFocusInWindow());
        portField.addActionListener(event -> connect());
        disconnectButton.addActionListener(event -> disconnect());
        loginButton.addActionListener(event -> authenticate(false));
        signupButton.addActionListener(event -> authenticate(true));
        usernameField.addActionListener(event -> passwordField.requestFocusInWindow());
        passwordField.addActionListener(event -> authenticate(false));
        refreshButton.addActionListener(event -> session.refreshRooms());
        createButton.addActionListener(event -> session.createRoom(roomNameField.getText()));
        roomNameField.addActionListener(event -> session.createRoom(roomNameField.getText()));
        joinButton.addActionListener(event -> joinSelected());
        readyButton.addActionListener(event -> session.toggleReady());
        leaveButton.addActionListener(event -> session.leaveRoom());
        leaveGameButton.addActionListener(event -> session.leaveRoom());
        roomTable.getSelectionModel().addListSelectionListener(event -> updateJoinButton());
        roomTable.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) { if (event.getClickCount() == 2) { joinSelected(); } }
        });
        roomTable.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "join");
        roomTable.getActionMap().put("join", new AbstractAction() {
            private static final long serialVersionUID = 1L;
            @Override public void actionPerformed(ActionEvent event) { joinSelected(); }
        });
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { filterRooms(); }
            @Override public void removeUpdate(DocumentEvent event) { filterRooms(); }
            @Override public void changedUpdate(DocumentEvent event) { filterRooms(); }
        });
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("F5"), "refresh");
        getActionMap().put("refresh", new AbstractAction() {
            private static final long serialVersionUID = 1L;
            @Override public void actionPerformed(ActionEvent event) { session.refreshRooms(); }
        });
        render(session.view());
    }

    private JPanel connectionPage() {
        JPanel form = column();
        form.add(description("함께 플레이할 서버에 연결하세요. 연결이 끝나면 로그인할 수 있습니다.", MUTED));
        form.add(Box.createVerticalStrut(28));
        form.add(labeled("서버 주소", hostField));
        form.add(Box.createVerticalStrut(16));
        form.add(labeled("포트", portField));
        form.add(Box.createVerticalStrut(24));
        form.add(actions(connectButton));
        form.add(Box.createVerticalGlue());
        return form;
    }

    private JPanel authPage() {
        JPanel form = column();
        form.add(description("처음이라면 아래 정보로 회원가입한 뒤 로그인하세요.", MUTED));
        form.add(Box.createVerticalStrut(28));
        form.add(labeled("아이디", usernameField));
        form.add(Box.createVerticalStrut(8));
        form.add(label("영문·숫자·밑줄 3~24자", 13, MUTED));
        form.add(Box.createVerticalStrut(20));
        form.add(labeled("비밀번호", passwordField));
        form.add(Box.createVerticalStrut(8));
        form.add(label("8~128자", 13, MUTED));
        form.add(Box.createVerticalStrut(24));
        form.add(actions(loginButton, signupButton));
        form.add(Box.createVerticalStrut(24));
        form.add(description("현재 계정은 서버가 실행되는 동안 유지됩니다. 서버를 재시작하면 다시 가입해야 합니다.", MUTED));
        form.add(Box.createVerticalGlue());
        return form;
    }

    private JPanel roomsPage() {
        JPanel page = transparent(new BorderLayout(0, 20));
        JPanel search = transparent(new BorderLayout(12, 10));
        search.add(labeled("방 이름 또는 ID 찾기", searchField), BorderLayout.CENTER);
        search.add(actions(refreshButton), BorderLayout.EAST);
        search.add(roomCount, BorderLayout.SOUTH);
        page.add(search, BorderLayout.NORTH);

        roomTable.setFont(BODY);
        roomTable.setRowHeight(46);
        roomTable.setBackground(SURFACE);
        roomTable.setForeground(TEXT);
        roomTable.setSelectionBackground(new Color(19, 96, 100));
        roomTable.setSelectionForeground(Color.WHITE);
        roomTable.setGridColor(new Color(59, 76, 98));
        roomTable.setShowVerticalLines(false);
        roomTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        roomTable.setFillsViewportHeight(true);
        roomTable.getTableHeader().setReorderingAllowed(false);
        roomTable.getTableHeader().setFont(BODY.deriveFont(Font.BOLD));
        roomTable.getTableHeader().setBackground(SURFACE);
        roomTable.getTableHeader().setForeground(TEXT);
        roomTable.getTableHeader().setPreferredSize(new Dimension(0, 40));
        DefaultTableCellRenderer renderer = new DefaultTableCellRenderer();
        renderer.putClientProperty("html.disable", Boolean.TRUE);
        renderer.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12));
        roomTable.setDefaultRenderer(Object.class, renderer);
        roomTable.getColumnModel().getColumn(0).setPreferredWidth(410);
        roomTable.getColumnModel().getColumn(1).setPreferredWidth(90);
        roomTable.getColumnModel().getColumn(2).setPreferredWidth(80);
        roomTable.getColumnModel().getColumn(3).setPreferredWidth(110);
        JScrollPane scroll = new JScrollPane(roomTable);
        scroll.getViewport().setBackground(SURFACE);
        scroll.setBorder(BorderFactory.createLineBorder(new Color(59, 76, 98)));
        JPanel list = transparent(new BorderLayout(0, 10));
        list.add(scroll, BorderLayout.CENTER);
        list.add(emptyRooms, BorderLayout.SOUTH);
        page.add(list, BorderLayout.CENTER);

        JPanel bottom = transparent(new BorderLayout(0, 20));
        JPanel selected = transparent(new BorderLayout());
        selected.add(label("각 방은 두 명이 함께 플레이합니다.", 13, MUTED), BorderLayout.WEST);
        selected.add(actions(joinButton), BorderLayout.EAST);
        bottom.add(selected, BorderLayout.NORTH);
        JPanel create = transparent(new BorderLayout(12, 0));
        create.add(labeled("새 방 이름", roomNameField), BorderLayout.CENTER);
        create.add(actions(createButton), BorderLayout.EAST);
        bottom.add(create, BorderLayout.SOUTH);
        page.add(bottom, BorderLayout.SOUTH);
        return page;
    }

    private JPanel lobbyPage() {
        JPanel page = transparent(new BorderLayout(0, 24));
        JPanel title = transparent(new BorderLayout(12, 8));
        title.add(lobbyTitle, BorderLayout.CENTER);
        title.add(lobbyCount, BorderLayout.EAST);
        page.add(title, BorderLayout.NORTH);
        JPanel center = column();
        JPanel members = new JPanel(new GridLayout(2, 1, 0, 1));
        members.setBackground(BACKGROUND);
        for (int i = 0; i < 2; i++) {
            JPanel row = new JPanel(new BorderLayout(12, 0));
            row.setBackground(SURFACE);
            row.setBorder(BorderFactory.createEmptyBorder(20, 22, 20, 22));
            row.add(memberLabels[i], BorderLayout.WEST);
            row.add(readyLabels[i], BorderLayout.EAST);
            members.add(row);
        }
        members.setMaximumSize(new Dimension(Integer.MAX_VALUE, 156));
        members.setAlignmentX(LEFT_ALIGNMENT);
        center.add(members);
        center.add(Box.createVerticalStrut(28));
        center.add(gameStatus);
        center.add(Box.createVerticalStrut(12));
        center.add(lobbyHint);
        center.add(Box.createVerticalGlue());
        page.add(center, BorderLayout.CENTER);
        page.add(actions(readyButton, leaveButton), BorderLayout.SOUTH);
        return page;
    }

    private void connect() {
        try { session.connect(hostField.getText(), Integer.parseInt(portField.getText().strip()), fingerprint); }
        catch (NumberFormatException e) { status.setForeground(ERROR); status.setText("포트는 1~65535 사이의 숫자로 입력하세요."); }
    }

    private void authenticate(boolean signup) {
        char[] password = passwordField.getPassword();
        try { session.authenticate(signup, usernameField.getText().strip(), new String(password)); }
        finally { Arrays.fill(password, '\0'); }
    }

    public void disconnect() { passwordField.setText(""); session.disconnect(); }
    RoomClientSession session() { return session; }

    private void joinSelected() {
        int row = roomTable.getSelectedRow();
        if (row >= 0 && row < roomModel.rooms.size() && joinButton.isEnabled()) { session.joinRoom(roomModel.rooms.get(row)); }
    }

    private void render(RoomClientSession.View view) {
        RoomClientSession.Stage previous = current == null ? null : current.stage();
        List<RoomCodec.RoomInfo> previousRooms = current == null ? null : current.rooms();
        current = view;
        boolean idle = !view.busy();
        boolean disconnected = view.stage() == RoomClientSession.Stage.DISCONNECTED;
        boolean wasPlaying = gameScreen != null && gamePage.isVisible();
        boolean playing = gameScreen != null && view.stage() == RoomClientSession.Stage.LOBBY
                && view.lobby() != null && view.lobby().phase() == LobbySnapshot.Phase.PLAYING
                && view.game() != null && !view.game().game().phase().terminal();
        heading.setText(playing ? "게임" : switch (view.stage()) {
            case DISCONNECTED, CONNECTING -> "서버 연결";
            case AUTH -> "로그인";
            case ROOMS -> "방 찾기";
            case LOBBY -> "대기실";
        });
        String page = playing ? "game" : switch (view.stage()) {
            case DISCONNECTED, CONNECTING -> "connection";
            case AUTH -> "auth";
            case ROOMS -> "rooms";
            case LOBBY -> "lobby";
        };
        pages.show(content, page);
        connectionLabel.setText(disconnected ? "연결 안 됨" : (view.username().isEmpty() ? "" : view.username() + " · ")
                + hostField.getText() + ":" + portField.getText());
        connectButton.setText(view.stage() == RoomClientSession.Stage.CONNECTING ? "연결 중…" : "연결");
        connectButton.setEnabled(disconnected);
        hostField.setEnabled(disconnected);
        portField.setEnabled(disconnected);
        disconnectButton.setVisible(!disconnected);
        usernameField.setEnabled(idle);
        passwordField.setEnabled(idle);
        loginButton.setEnabled(idle);
        signupButton.setEnabled(idle);
        refreshButton.setEnabled(idle);
        createButton.setEnabled(idle);
        roomNameField.setEnabled(idle);
        leaveButton.setEnabled(idle);
        leaveGameButton.setEnabled(idle);
        status.setForeground(view.error() ? ERROR : TEXT);
        status.setText(playing && !view.busy() && !view.error() ? "" : view.message());
        if (previousRooms != view.rooms()) { filterRooms(); }
        updateJoinButton();
        if (view.lobby() != null) { renderLobby(view); }
        updateGameScreen(view);
        if (playing && !wasPlaying) { SwingUtilities.invokeLater(this::focusActiveGame); }
        if (!playing && wasPlaying && view.stage() == RoomClientSession.Stage.LOBBY) {
            SwingUtilities.invokeLater(readyButton::requestFocusInWindow);
        }
        if (previous != view.stage()) {
            if (view.stage() != RoomClientSession.Stage.AUTH) { passwordField.setText(""); }
            SwingUtilities.invokeLater(() -> {
                switch (view.stage()) {
                    case DISCONNECTED -> hostField.requestFocusInWindow();
                    case AUTH -> usernameField.requestFocusInWindow();
                    case ROOMS -> searchField.requestFocusInWindow();
                    case LOBBY -> readyButton.requestFocusInWindow();
                    default -> { }
                }
            });
        }
    }

    void focusActiveGame() {
        if (gameScreen != null && gameScreen.component().isShowing()) {
            gameScreen.component().requestFocusInWindow();
        }
    }

    private void renderLobby(RoomClientSession.View view) {
        LobbySnapshot lobby = view.lobby();
        lobbyTitle.setText(view.roomName() + " · " + view.roomId());
        lobbyCount.setText(lobby.members().size() + " / 2명");
        boolean selfReady = false;
        for (int i = 0; i < 2; i++) {
            if (i < lobby.members().size()) {
                LobbySnapshot.Member member = lobby.members().get(i);
                boolean self = member.playerId().equals(view.selfPlayerId());
                memberLabels[i].setText(member.playerId() + (self ? "  (나)" : ""));
                memberLabels[i].setForeground(self ? ACCENT : TEXT);
                readyLabels[i].setText(member.ready() ? "준비 완료" : "준비 전");
                readyLabels[i].setForeground(member.ready() ? ACCENT : MUTED);
                if (self) { selfReady = member.ready(); }
            } else {
                memberLabels[i].setText("참가 대기 중");
                memberLabels[i].setForeground(MUTED);
                readyLabels[i].setText("");
            }
        }
        readyButton.setText(selfReady ? "준비 취소" : "준비");
        readyButton.setEnabled(!view.busy() && lobby.phase() == LobbySnapshot.Phase.WAITING);
        if (lobby.phase() == LobbySnapshot.Phase.PLAYING) {
            gameStatus.setText("경기 진행 중" + (view.game() == null ? "" : " · " + view.game().game().stageId() + " 스테이지"));
            lobbyHint.setText("경기 상태는 서버와 동기화됩니다. 방을 나가면 진행 중인 경기가 취소됩니다.");
        } else if (view.game() != null && view.game().game().phase().terminal()) {
            gameStatus.setText(switch (view.game().game().phase()) {
                case CLEARED -> "경기를 클리어했습니다.";
                case FAILED -> "경기가 종료되었습니다.";
                default -> "경기가 취소되었습니다.";
            });
            lobbyHint.setText("두 명 모두 준비하면 새 경기를 시작합니다.");
        } else {
            gameStatus.setText(lobby.members().size() < 2 ? "다른 플레이어를 기다리고 있습니다." : "준비를 눌러 경기를 시작하세요.");
            lobbyHint.setText("두 명 모두 준비하면 경기가 자동으로 시작됩니다. 준비 상태는 언제든 취소할 수 있습니다.");
        }
    }

    private void updateGameScreen(RoomClientSession.View view) {
        if (gameScreen == null) { return; }
        if (screenRoom != null && !screenRoom.equals(view.roomId())) {
            gameScreen.leaveRoom(); screenRoom = null; screenLobby = null; screenGame = null;
        }
        if (view.roomId() != null && screenRoom == null) {
            screenRoom = view.roomId();
            gameScreen.enterRoom(view.selfPlayerId(), session::sendInput);
        }
        if (view.lobby() != null && !view.lobby().equals(screenLobby)) {
            screenLobby = view.lobby(); gameScreen.showLobby(screenLobby);
        }
        if (view.game() != null && view.game() != screenGame) { screenGame = view.game(); gameScreen.showGame(screenGame); }
    }

    private void filterRooms() {
        if (current == null) { return; }
        int selected = roomTable.getSelectedRow();
        String selectedId = selected < 0 || selected >= roomModel.rooms.size() ? null : roomModel.rooms.get(selected).roomId();
        String query = searchField.getText().strip().toLowerCase(Locale.ROOT);
        roomModel.rooms = current.rooms().stream().filter(room -> room.name().toLowerCase(Locale.ROOT).contains(query)
                || room.roomId().toLowerCase(Locale.ROOT).contains(query)).toList();
        roomModel.fireTableDataChanged();
        for (int i = 0; i < roomModel.rooms.size(); i++) {
            if (roomModel.rooms.get(i).roomId().equals(selectedId)) { roomTable.setRowSelectionInterval(i, i); break; }
        }
        roomCount.setText("표시 " + roomModel.rooms.size() + " / 전체 " + current.rooms().size() + "개");
        emptyRooms.setVisible(roomModel.rooms.isEmpty());
        emptyRooms.setText(query.isEmpty() ? "아직 방이 없습니다. 새 방을 만들어 보세요." : "조건에 맞는 방이 없습니다. 검색어를 바꾸거나 새 방을 만드세요.");
        updateJoinButton();
    }

    private void updateJoinButton() {
        int row = roomTable.getSelectedRow();
        boolean available = current != null && current.stage() == RoomClientSession.Stage.ROOMS && !current.busy()
                && row >= 0 && row < roomModel.rooms.size();
        if (available) {
            RoomCodec.RoomInfo room = roomModel.rooms.get(row);
            available = room.members() < 2 && room.phase() == LobbySnapshot.Phase.WAITING;
        }
        joinButton.setEnabled(available);
    }

    private static JLabel label(String text, int size, Color color) {
        JLabel label = new JLabel(text);
        label.putClientProperty("html.disable", Boolean.TRUE);
        label.setFont(BODY.deriveFont(size >= 17 ? Font.BOLD : Font.PLAIN, size));
        label.setForeground(color);
        label.setAlignmentX(LEFT_ALIGNMENT);
        return label;
    }

    private static JTextArea description(String text, Color color) {
        JTextArea area = new JTextArea(text);
        area.setFont(BODY);
        area.setForeground(color);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setEditable(false);
        area.setFocusable(false);
        area.setAlignmentX(LEFT_ALIGNMENT);
        area.setMaximumSize(new Dimension(Integer.MAX_VALUE, 62));
        return area;
    }

    private static JTextField field(String name, int columns) {
        JTextField field = new JTextField(columns);
        field.setName(name);
        styleField(field);
        return field;
    }

    private static void styleField(JTextField field) {
        field.setFont(BODY);
        field.setForeground(TEXT);
        field.setBackground(SURFACE);
        field.setCaretColor(ACCENT);
        field.setSelectionColor(new Color(19, 96, 100));
        field.setSelectedTextColor(Color.WHITE);
        field.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(99, 119, 144)),
                BorderFactory.createEmptyBorder(10, 12, 10, 12)));
    }

    private static JButton button(String text, String name, boolean primary) {
        JButton button = new JButton(text);
        button.setName(name);
        button.setFont(BODY.deriveFont(Font.BOLD));
        button.setForeground(primary ? BACKGROUND : TEXT);
        button.setBackground(primary ? ACCENT : SURFACE);
        button.setOpaque(true);
        button.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(primary ? ACCENT : MUTED),
                BorderFactory.createEmptyBorder(11, 20, 11, 20)));
        return button;
    }

    private static JPanel transparent(java.awt.LayoutManager layout) {
        JPanel panel = new JPanel(layout);
        panel.setOpaque(false);
        return panel;
    }

    private static JPanel column() {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        return panel;
    }

    private static JPanel labeled(String text, JComponent component) {
        JPanel panel = transparent(new BorderLayout(0, 8));
        JLabel label = label(text, 14, TEXT);
        label.setLabelFor(component);
        component.getAccessibleContext().setAccessibleName(text);
        panel.add(label, BorderLayout.NORTH);
        panel.add(component, BorderLayout.CENTER);
        panel.setAlignmentX(LEFT_ALIGNMENT);
        panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 78));
        return panel;
    }

    private static JPanel actions(JButton... buttons) {
        JPanel panel = transparent(new FlowLayout(FlowLayout.LEFT, 0, 0));
        for (int i = 0; i < buttons.length; i++) {
            if (i > 0) { panel.add(Box.createHorizontalStrut(10)); }
            panel.add(buttons[i]);
        }
        panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
        panel.setAlignmentX(LEFT_ALIGNMENT);
        return panel;
    }

    private static final class RoomTableModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private transient List<RoomCodec.RoomInfo> rooms = List.of();
        private final String[] columns = {"방 이름", "방 ID", "인원", "상태"};
        @Override public int getRowCount() { return rooms.size(); }
        @Override public int getColumnCount() { return columns.length; }
        @Override public String getColumnName(int column) { return columns[column]; }
        @Override public Object getValueAt(int row, int column) {
            RoomCodec.RoomInfo room = rooms.get(row);
            return switch (column) {
                case 0 -> room.name();
                case 1 -> room.roomId();
                case 2 -> room.members() + " / 2";
                default -> room.phase() == LobbySnapshot.Phase.PLAYING ? "경기 중" : room.members() == 2 ? "정원 마감" : "입장 가능";
            };
        }
    }
}
