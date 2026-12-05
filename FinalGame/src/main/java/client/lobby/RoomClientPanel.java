import java.awt.AlphaComposite;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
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
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.Border;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/** 타이틀·로그인·방 목록·대기실을 서버가 확정한 상태에 연결한다. */
public final class RoomClientPanel extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final Color ERROR = new Color(0xFFB6BA);
    private static final int FRAME_DELAY_MS = 16;
    private static final long FADE_OUT_NANOS = 700_000_000L;
    private static final long BLACKOUT_HOLD_NANOS = 330_000_000L;
    private static final long FADE_IN_NANOS = 850_000_000L;

    private enum Page { HOME, CONNECTION, AUTH, CREATE, ROOMS, LOBBY, SETTINGS, NICKNAME, AUDIO, SHOP, CODEX, ACHIEVEMENTS, GAME }
    private enum AuthAction { LOGIN, SIGNUP }
    private enum GameEntry { NONE, DARKENING, REVEALING }
    private enum CostumePart { HOODIE, SHELL }

    private final transient RoomClientSession session;
    private final transient GameScreen gameScreen;
    private final transient ClientAudio audio;
    private final transient HitboxOption hitboxes;
    private final transient VolumeRow musicVolume;
    private final transient VolumeRow effectVolume;
    private Page audioReturn = Page.SETTINGS;
    private final String fingerprint;
    private final CardLayout pages = new CardLayout();
    private final JPanel content = new JPanel(pages);
    private final RoomMenuArt.PaperPage loginScene;
    private final transient Timer animation = new Timer(50, event -> content.repaint());
    private final transient Timer gameEntryTimer = new Timer(FRAME_DELAY_MS, event -> advanceGameEntry());
    private final transient Timer returnToLobby;
    private final transient RoomMenuArt.LampAnimation lampAnimation =
            new RoomMenuArt.LampAnimation(System.nanoTime(), ThreadLocalRandom.current());
    private final JTextArea status = new JTextArea(2, 1);
    private final JTextField hostField = field("serverHost");
    private final JTextField portField = field("serverPort");
    private final RoomMenuArt.MenuButton lobbyChatButton = button("대화", "lobbyChat", MvpPaperButton.Icon.CHAT);
    private final LobbyChat lobbyChat = new LobbyChat();
    private final JTextField nickname = field("nickname");
    private final JLabel tag = label("", 11, RoomMenuArt.INK, SwingConstants.CENTER);
    private final RoomMenuArt.MenuButton editName = button("닉네임 변경", "changeNickname", MvpPaperButton.Icon.EDIT);
    private final RoomMenuArt.MenuButton saveName = button("저장", "saveNickname", MvpPaperButton.Icon.CHECK);
    private final RoomMenuArt.MenuButton cancelName = button("뒤로", "cancelNickname", MvpPaperButton.Icon.BACK);
    private final JTextField usernameField = field("username");
    private final JPasswordField passwordField = new JPasswordField();
    private final JTextField searchField = field("roomSearch");
    private final JTextField roomNameField = field("roomName");
    private final RoomMenuArt.MenuButton startCreate = button("방 만들기", "startCreate", MvpPaperButton.Icon.CREATE);
    private final RoomMenuArt.MenuButton startJoin = button("방 참가", "startJoin", MvpPaperButton.Icon.ROOMS);
    private final RoomMenuArt.MenuButton settings = button("설정", "settings", MvpPaperButton.Icon.SETTINGS);
    private final RoomMenuArt.MenuButton exit = button("나가기", "exit", MvpPaperButton.Icon.EXIT);
    private final RoomMenuArt.MenuButton connectButton = button("연결", "connect", MvpPaperButton.Icon.LOGIN);
    private final RoomMenuArt.MenuButton disconnectButton = button("연결 종료", "disconnect", MvpPaperButton.Icon.EXIT);
    private final RoomMenuArt.MenuButton settingsDisconnect = button("연결 종료", "settingsDisconnect", MvpPaperButton.Icon.EXIT);
    private final RoomMenuArt.MenuButton loginButton = button("로그인", "login", MvpPaperButton.Icon.LOGIN);
    private final RoomMenuArt.MenuButton signupButton = button("회원가입", "signup", MvpPaperButton.Icon.SIGNUP);
    private final RoomMenuArt.MenuButton refreshButton = button("새로고침", "refreshRooms", MvpPaperButton.Icon.REFRESH);
    private final RoomMenuArt.MenuButton createButton = button("만들기", "createRoom", MvpPaperButton.Icon.CREATE);
    private final RoomMenuArt.MenuButton joinButton = button("입장", "joinRoom", MvpPaperButton.Icon.ROOMS);
    private final RoomMenuArt.MenuButton spectateButton = button("관전", "spectateRoom", MvpPaperButton.Icon.EYE);
    private final RoomMenuArt.MenuButton readyButton = button("준비", "ready", MvpPaperButton.Icon.CHECK);
    private final RoomMenuArt.MenuButton leaveButton = button("나가기", "leaveRoom", MvpPaperButton.Icon.EXIT);
    private final RoomMenuArt.MenuButton leaveGameButton = button("방 나가기", "leaveGame", MvpPaperButton.Icon.EXIT);
    private final RoomMenuArt.MenuButton bookButton = button("도감", "codex", MvpPaperButton.Icon.BOOK);
    private Page bookOrigin = Page.HOME;
    private final RoomMenuArt.MenuButton bookBack = button("뒤로", "codexBack", MvpPaperButton.Icon.BACK);
    private final RoomMenuArt.MenuButton wardrobeMarks = button("도감 장식", "wardrobeMarks", MvpPaperButton.Icon.STAR);
    private final RoomMenuArt.MenuButton achievementTitles = button("칭호", "achievementTitles", MvpPaperButton.Icon.STAR);
    private final CodexPanel bookPanel;
    private transient Codex displayedBook;
    private final RoomMenuArt.MenuButton shopButton = button("치장", "shop", MvpPaperButton.Icon.SHIRT);
    private final transient CostumeRow hoodieRow = new CostumeRow("상의", "hoodie");
    private final transient CostumeRow shellRow = new CostumeRow("등딱지", "shell");
    private final RoomMenuArt.MenuButton applyStyle = button("적용", "applyStyle", MvpPaperButton.Icon.CHECK);
    private final RoomMenuArt.MenuButton shopBack = backButton("shopBack");
    private final RoomMenuArt.MenuButton achievementsTab = button("업적", "achievementsTab", MvpPaperButton.Icon.STAR);
    private final RoomMenuArt.MenuButton settingsSound = audioButton("settingsAudio", Page.SETTINGS);
    private final RoomMenuArt.MenuButton achievementsBack = backButton("achievementsBack", Page.SETTINGS);
    private final JLabel[] goalCounts = new JLabel[MatchStore.Goal.values().length];
    private final RoomMenuArt.MenuButton[] goalActions = new RoomMenuArt.MenuButton[MatchStore.Goal.values().length];
    private final RoomMenuArt.MenuButton[] goalPreviews = new RoomMenuArt.MenuButton[MatchStore.Goal.values().length];
    private final CostumePreview rewardPreview;
    private final CostumePreview costumePreview;
    private transient PlayerOutfit.Body draftStyle;
    private CostumePart costumePart = CostumePart.HOODIE;
    private MatchStore.Item previewedReward;
    private transient java.util.concurrent.CompletableFuture<Void> roomFrames = java.util.concurrent.CompletableFuture.completedFuture(null);
    private final RoomTableModel roomModel = new RoomTableModel();
    private final JTable roomTable = new RoomTable();
    private final JLabel roomCount = label("", 9, RoomMenuArt.MUTED, SwingConstants.LEFT);
    private final JLabel emptyRooms = label("", 10, RoomMenuArt.MUTED, SwingConstants.CENTER);
    private final JLabel authNotice = label("", 10, RoomMenuArt.WINE, SwingConstants.CENTER);
    private final JLabel lobbyTitle = label("", 14, RoomMenuArt.INK, SwingConstants.CENTER);
    private final JLabel lobbyName = label("", 9, RoomMenuArt.MUTED, SwingConstants.CENTER);
    private final JLabel gameStatus = label("", 10, RoomMenuArt.MUTED, SwingConstants.CENTER);
    private final MemberSlot selfSlot;
    private final MemberSlot teamSlot;
    private transient RoomClientSession.View current;
    private GameEntry gameEntry = GameEntry.NONE;
    private long entryPhaseStartedAt;
    private float blackout;
    private boolean firstNickname;
    private Page activePage;
    private AuthAction recentAuth;
    private AuthAction authAfterConnect;
    private String screenRoom;
    private transient LobbySnapshot screenLobby;
    private transient VerifiedSnapshot screenGame;
    private boolean screenChatEnabled;
    private boolean screenSignals;
    private long screenPresence;

    // 기본 던전 프로토콜의 메뉴 화면을 만든다.
    public RoomClientPanel(String host, int port, String fingerprint, GameScreen gameScreen) {
        this(host, port, fingerprint, gameScreen, RoomCodec.DUNGEON_VERSION);
    }

    // 지정한 프로토콜로 메뉴와 오디오를 준비한다.
    RoomClientPanel(String host, int port, String fingerprint, GameScreen gameScreen, String version) {
        this(host, port, fingerprint, gameScreen, version, new ClientAudio(), new HitboxOption());
    }

    // 메뉴 페이지와 입력을 구성하고 방 세션을 화면에 연결한다.
    RoomClientPanel(String host, int port, String fingerprint, GameScreen gameScreen, String version, ClientAudio audio,
            HitboxOption hitboxes) {
        super(new BorderLayout());
        this.audio = audio;
        this.hitboxes = hitboxes;
        musicVolume = new VolumeRow(ClientVolume.Channel.MUSIC, "music", "배경음악");
        effectVolume = new VolumeRow(ClientVolume.Channel.EFFECTS, "effects", "효과음");
        this.fingerprint = fingerprint == null ? "" : fingerprint.strip();
        this.gameScreen = gameScreen;
        selfSlot = new MemberSlot("selfSlot", gameScreen);
        teamSlot = new MemberSlot("teamSlot", gameScreen);
        costumePreview = new CostumePreview(gameScreen, "costumePreview", this::menuLamp);
        rewardPreview = new CostumePreview(gameScreen, "rewardPreview", this::menuLamp);
        session = new RoomClientSession(version, this::render, this::showRoomChat, signal -> {
            if (gameScreen != null) { gameScreen.showSignal(signal); }
        });
        session.onWhisper((caption, text) -> {
            lobbyChat.append(caption + " · " + text);
            if (gameScreen != null) { gameScreen.showWhisper(caption, text); }
        });
        session.onMembers(members -> {
            if (activePage == Page.GAME && gameScreen != null) { gameScreen.showMembers(members); }
            else { lobbyChat.showMembers(members); }
        });
        returnToLobby = new Timer(0, event -> render(session.view()));
        returnToLobby.setRepeats(false);
        if (gameScreen != null) { gameScreen.onResultSkipped(() -> render(session.view())); }
        setBackground(RoomMenuArt.BACKGROUND);
        setPreferredSize(new Dimension(1120, 672));
        hostField.setText(host);
        portField.setText(Integer.toString(port));
        passwordField.setName("password");
        styleField(passwordField);
        status.setName("status");
        status.setFont(RoomMenuArt.FONT.deriveFont(14f));
        status.setBackground(RoomMenuArt.BACKGROUND);
        status.setBorder(BorderFactory.createEmptyBorder(3, 18, 6, 18));
        status.setLineWrap(true);
        status.setWrapStyleWord(true);
        status.setEditable(false);
        status.setFocusable(false);
        status.getAccessibleContext().setAccessibleName("연결 및 요청 상태");
        authNotice.setName("authNotice");
        lobbyTitle.setName("lobbyTitle");
        gameStatus.setName("gameStatus");

        bookPanel = new CodexPanel(gameScreen, bookBack, button("보상 · 칭호", "codexRewards", MvpPaperButton.Icon.STAR),
                session, (text, name) -> button(text, name, MvpPaperButton.Icon.NONE));
        bookBack.addActionListener(event -> showPage(bookOrigin));
        wardrobeMarks.addActionListener(event -> openBook(true));
        achievementTitles.addActionListener(event -> openBook(true));
        content.add(bookPanel, Page.CODEX.name());
        bookButton.addActionListener(event -> openBook(false));
        content.add(mainPage(), Page.HOME.name());
        content.add(connectionPage(), Page.CONNECTION.name());
        loginScene = authPage();
        content.add(loginScene, Page.AUTH.name());
        content.add(createPage(), Page.CREATE.name());
        content.add(roomsPage(), Page.ROOMS.name());
        content.add(lobbyPage(), Page.LOBBY.name());
        content.add(shopPage(), Page.SHOP.name());
        content.add(achievementsPage(), Page.ACHIEVEMENTS.name());
        content.add(nicknamePage(), Page.NICKNAME.name());
        content.add(settingsPage(), Page.SETTINGS.name());
        content.add(audioPage(), Page.AUDIO.name());
        if (gameScreen != null) { content.add(gamePage(gameScreen), Page.GAME.name()); }
        add(content, BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);

        startCreate.addActionListener(event -> openRoomFlow(Page.CREATE));
        startJoin.addActionListener(event -> openRoomFlow(Page.ROOMS));
        settings.addActionListener(event -> showPage(Page.SETTINGS));
        shopButton.addActionListener(event -> {
            if (current.stage() == RoomClientSession.Stage.ROOMS && current.costumes() != null) {
                draftStyle = null;
                costumePart = CostumePart.HOODIE;
                showPage(Page.SHOP);
            }
        });
        achievementsTab.addActionListener(event -> {
            previewedReward = null;
            showPage(Page.ACHIEVEMENTS);
        });
        applyStyle.addActionListener(event -> session.selectStyle(draftStyle));
        exit.addActionListener(event -> closeWindow());
        connectButton.addActionListener(event -> connect());
        hostField.addActionListener(event -> portField.requestFocusInWindow());
        portField.addActionListener(event -> connectButton.doClick(0));
        disconnectButton.addActionListener(event -> disconnect());
        settingsDisconnect.addActionListener(event -> disconnect());
        loginButton.addActionListener(event -> authenticate(AuthAction.LOGIN));
        signupButton.addActionListener(event -> authenticate(AuthAction.SIGNUP));
        usernameField.addActionListener(event -> passwordField.requestFocusInWindow());
        passwordField.addActionListener(event -> loginButton.doClick(0));
        refreshButton.addActionListener(event -> session.refreshRooms());
        createButton.addActionListener(event -> session.createRoom(roomNameField.getText()));
        roomNameField.addActionListener(event -> createButton.doClick(0));
        joinButton.addActionListener(event -> joinSelected());
        spectateButton.addActionListener(event -> spectateSelected());
        spectateButton.setToolTipText("선택한 방의 경기를 관전 (방마다 최대 " + RoomCodec.MAX_SPECTATORS + "명)");
        spectateButton.setVisible(false);
        readyButton.addActionListener(event -> session.toggleReady());
        leaveButton.addActionListener(event -> session.leaveRoom());
        leaveGameButton.addActionListener(event -> session.leaveRoom());
        roomTable.getSelectionModel().addListSelectionListener(event -> updateJoinButton());
        roomTable.addMouseListener(new MouseAdapter() {
            // 방 목록의 행을 더블클릭하면 그 방에 입장한다.
            @Override public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() == 2 && roomTable.rowAtPoint(event.getPoint()) >= 0) { joinButton.doClick(0); }
            }
        });
        roomTable.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "join");
        roomTable.getActionMap().put("join", new AbstractAction() {
            private static final long serialVersionUID = 1L;
            // 방 목록에서 선택한 방의 입장 버튼을 실행한다.
            @Override public void actionPerformed(ActionEvent event) { joinButton.doClick(0); }
        });
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            // 방 검색어를 입력하면 방 목록을 다시 필터링한다.
            @Override public void insertUpdate(DocumentEvent event) { filterRooms(); }
            // 방 검색어를 지우면 방 목록을 다시 필터링한다.
            @Override public void removeUpdate(DocumentEvent event) { filterRooms(); }
            // 검색 필드 속성이 바뀌면 방 목록을 다시 필터링한다.
            @Override public void changedUpdate(DocumentEvent event) { filterRooms(); }
        });
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("F5"), "refresh");
        getActionMap().put("refresh", new AbstractAction() {
            private static final long serialVersionUID = 1L;
            // 방 목록 화면에서 새로고침 단축키를 처리한다.
            @Override public void actionPerformed(ActionEvent event) {
                if (activePage == Page.ROOMS) { refreshButton.doClick(0); }
            }
        });
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) { updateAnimation(); }
        });
        showPage(Page.AUTH);
        render(session.view());
    }

    // 공통 메뉴 배경과 캐릭터를 갖춘 종이 페이지를 만든다.
    private RoomMenuArt.PaperPage paperPage(RoomMenuArt.Decorations decorations) {
        return new RoomMenuArt.PaperPage(decorations, this::menuLamp, this::paintMenuOutfit);
    }

    // 입장 화면 기준으로 메뉴 타이틀의 위치를 구한다.
    java.awt.Rectangle entryTitleBounds(JComponent overlay) {
        return SwingUtilities.convertRectangle(loginScene, loginScene.titleBounds(), overlay);
    }

    // 메뉴 타이틀의 표시 여부를 바꾸고 필요한 포커스를 잡는다.
    void showEntryTitle(boolean visible) {
        loginScene.showTitle(visible);
        if (visible && activePage == Page.AUTH) { usernameField.requestFocusInWindow(); }
    }

    // 메인 메뉴의 버전과 이동 버튼을 배치한다.
    private RoomMenuArt.PaperPage mainPage() {
        var page = paperPage(RoomMenuArt.Decorations.MAIN);
        placeVersion(page, "mainVersion");
        page.place(startCreate, 79, 113, 134, 23);
        page.place(startJoin, 79, 139, 134, 23);
        page.place(bookButton, 79, 165, 134, 23);
        page.place(settings, 79, 191, 134, 23);
        page.place(exit, 79, 217, 134, 23);
        page.place(shopButton, 446, 265, 85, 23);
        return page;
    }

    // 후드와 등껍질을 고르는 치장 화면을 구성한다.
    private RoomMenuArt.PaperPage shopPage() {
        var page = paperPage(RoomMenuArt.Decorations.WARDROBE);
        page.setName("costumeShop");
        placeVersion(page, "wardrobeVersion");
        bindCostumeKey(page, KeyEvent.VK_UP, "previousCostumePart", () -> moveCostumePart(-1));
        bindCostumeKey(page, KeyEvent.VK_DOWN, "nextCostumePart", () -> moveCostumePart(1));
        bindCostumeKey(page, KeyEvent.VK_LEFT, "previousCostume", () -> cycleCostume(-1));
        bindCostumeKey(page, KeyEvent.VK_RIGHT, "nextCostume", () -> cycleCostume(1));
        page.place(title("치장"), 73, 112, 148, 18);
        placeCostumeRow(page, hoodieRow, CostumePart.HOODIE, 150);
        placeCostumeRow(page, shellRow, CostumePart.SHELL, 177);
        page.place(wardrobeMarks, 110, 198, 80, 16);
        page.place(shopBack, 73, 219, 55, 19);
        page.place(applyStyle, 163, 219, 58, 19);
        costumePreview.placeOn(page);
        return page;
    }

    // 외형 항목의 앞뒤 선택 버튼과 조작을 배치한다.
    private void placeCostumeRow(RoomMenuArt.PaperPage page, CostumeRow row, CostumePart part, int y) {
        row.previous.addActionListener(event -> cycleCostume(part, -1));
        row.next.addActionListener(event -> cycleCostume(part, 1));
        var selectRow = new FocusAdapter() {
            // 포커스를 받은 행을 현재 선택 중인 외형 종류로 바꾼다.
            @Override public void focusGained(FocusEvent event) {
                if (activePage == Page.SHOP && costumePart != part) {
                    costumePart = part;
                    renderWardrobe(current);
                }
            }
        };
        row.previous.addFocusListener(selectRow);
        row.next.addFocusListener(selectRow);
        page.place(row.title, 76, y, 46, 19);
        page.place(row.previous, 126, y, 21, 19);
        page.place(row.option, 150, y, 45, 19);
        page.place(row.next, 198, y, 21, 19);
    }

    // 치장 화면의 선택 동작을 단축키에 연결한다.
    private static void bindCostumeKey(JComponent page, int key, String action, Runnable select) {
        page.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(key, 0), action);
        page.getActionMap().put(action, new AbstractAction() {
            private static final long serialVersionUID = 1L;
            // 등록된 외형 선택 동작을 실행한다.
            @Override public void actionPerformed(ActionEvent event) { select.run(); }
        });
    }

    // 업적 진행과 해금 보상을 보여 주는 화면을 구성한다.
    private RoomMenuArt.PaperPage achievementsPage() {
        var page = paperPage(RoomMenuArt.Decorations.WARDROBE);
        page.setName("costumeAchievements");
        placeVersion(page, "achievementsVersion");
        page.place(title("업적"), 73, 111, 148, 16);
        for (var goal : MatchStore.Goal.values()) {
            int row = 128 + goal.ordinal() * 18;
            page.place(label(goal.label, 8, RoomMenuArt.INK, SwingConstants.LEFT), 73, row, 73, 9);
            JLabel count = label("", 7, RoomMenuArt.INK, SwingConstants.LEFT);
            count.setName("goal-" + goal.name());
            goalCounts[goal.ordinal()] = count;
            page.place(count, 73, row + 9, 70, 9);

            MatchStore.Item reward = goal.reward();
            page.place(label(reward.label, 8, RoomMenuArt.INK, SwingConstants.CENTER), 147, row, 74, 9);
            var action = button("잠김", "reward-" + reward.name(), MvpPaperButton.Icon.NONE);
            action.setFont(RoomMenuArt.FONT.deriveFont(8f));
            action.addActionListener(event -> session.changeCostume(reward));
            goalActions[goal.ordinal()] = action;
            page.place(action, 147, row + 8, 31, 10);
            var preview = button("미리보기", "preview-" + reward.name(), MvpPaperButton.Icon.NONE);
            preview.setFont(RoomMenuArt.FONT.deriveFont(8f));
            preview.getAccessibleContext().setAccessibleName(reward.label + " 미리보기");
            preview.addActionListener(event -> {
                previewedReward = reward;
                renderAchievements(current);
            });
            goalPreviews[goal.ordinal()] = preview;
            page.place(preview, 181, row + 8, 40, 10);
        }
        page.place(achievementTitles, 166, 221, 55, 18);
        page.place(achievementsBack, 73, 221, 55, 18);
        rewardPreview.placeOn(page);
        return page;
    }

    // 서버 주소와 포트, 지문을 입력하는 화면을 구성한다.
    private RoomMenuArt.PaperPage connectionPage() {
        var page = paperPage(RoomMenuArt.Decorations.NONE);
        page.place(title("서버 연결"), 76, 114, 140, 22);
        page.place(fieldLabel("서버 주소", hostField), 79, 140, 134, 13);
        page.place(hostField, 79, 154, 134, 19);
        page.place(fieldLabel("포트", portField), 79, 177, 134, 13);
        page.place(portField, 79, 191, 62, 19);
        page.place(audioButton("connectionAudio", Page.CONNECTION), 150, 191, 63, 19);
        page.place(backButton("connectionBack"), 76, 225, 52, 20);
        page.place(connectButton, 134, 225, 82, 20);
        page.place(disconnectButton, 134, 225, 82, 20);
        return page;
    }

    // 프로필을 바탕으로 닉네임 설정 화면을 연다.
    private void openNickname() {
        AccountProfile profile = current.profile();
        firstNickname = profile.nickname() == null;
        nickname.setText(profile.nickname());
        tag.setText("고유 태그  " + profile.tag());
        cancelName.setText(profile.nickname() == null ? "로그아웃" : "뒤로");
        showPage(Page.NICKNAME);
    }

    // 닉네임 편집 필드와 저장 버튼을 배치한다.
    private RoomMenuArt.PaperPage nicknamePage() {
        var page = paperPage(RoomMenuArt.Decorations.SETTINGS);
        page.place(label("닉네임 설정", 13, RoomMenuArt.INK, SwingConstants.CENTER), 70, 119, 152, 18);
        tag.setName("accountTag");
        page.place(tag, 64, 141, 164, 15);
        page.place(nickname, 79, 161, 134, 18);
        page.place(label("한글·영문·숫자·밑줄 1~12자", 9, RoomMenuArt.MUTED, SwingConstants.CENTER), 64, 181, 164, 14);
        page.place(label("같은 닉네임도 사용할 수 있어요", 9, RoomMenuArt.MUTED, SwingConstants.CENTER), 64, 195, 164, 14);
        page.place(cancelName, 79, 215, 63, 20);
        page.place(saveName, 150, 215, 63, 20);
        nickname.addActionListener(event -> saveName.doClick(0));
        saveName.addActionListener(event -> session.rename(nickname.getText()));
        cancelName.addActionListener(event -> {
            if (current.profile().nickname() == null) { disconnect(); }
            else { showPage(Page.SETTINGS); }
        });
        return page;
    }

    // 닉네임, 음량, 피격 범위, 업적 설정 메뉴를 구성한다.
    private RoomMenuArt.PaperPage settingsPage() {
        var page = paperPage(RoomMenuArt.Decorations.SETTINGS);
        placeVersion(page, "settingsVersion");
        page.place(label("설정", 12, RoomMenuArt.INK, SwingConstants.CENTER), 76, 110, 140, 16);
        page.place(settingsSound, 79, 128, 134, 17);
        editName.addActionListener(event -> openNickname());
        page.place(editName, 79, 185, 134, 17);
        var hitboxButton = button("", "toggleHitboxes", MvpPaperButton.Icon.BOX);
        hitboxButton.setToolTipText("플레이어와 몬스터의 피격 반경을 둘러싼 사각형을 표시합니다.");
        hitboxButton.addActionListener(event -> {
            hitboxes.toggle();
            applyHitboxOption(hitboxButton);
        });
        applyHitboxOption(hitboxButton);
        page.place(hitboxButton, 79, 147, 134, 17);
        page.place(achievementsTab, 79, 166, 134, 17);
        page.place(settingsDisconnect, 79, 204, 134, 17);
        var back = button("뒤로", "settingsBack", MvpPaperButton.Icon.BACK);
        back.addActionListener(event -> showPage(Page.HOME));
        page.place(back, 79, 223, 134, 17);
        return page;
    }

    // 피격 범위 설정을 버튼 문구와 선택 상태에 반영한다.
    private void applyHitboxOption(RoomMenuArt.MenuButton button) {
        button.setSelected(hitboxes.enabled());
        button.setText("피격범위 활성화 · " + (hitboxes.enabled() ? "켜짐" : "꺼짐"));
        if (gameScreen != null) { gameScreen.showHitboxes(hitboxes.enabled()); }
    }

    // 호출한 페이지를 기억하고 음량 화면을 여는 버튼을 만든다.
    private RoomMenuArt.MenuButton audioButton(String name, Page origin) {
        var button = button("소리", name, MvpPaperButton.Icon.SOUND);
        button.addActionListener(event -> { audioReturn = origin; showPage(Page.AUDIO); });
        return button;
    }

    // 음악과 효과음 볼륨 조절 화면을 구성한다.
    private RoomMenuArt.PaperPage audioPage() {
        var page = paperPage(RoomMenuArt.Decorations.SETTINGS);
        placeVersion(page, "audioVersion");
        page.place(title("소리"), 76, 115, 140, 19);
        musicVolume.place(page, 150);
        effectVolume.place(page, 178);
        var back = button("뒤로", "audioBack", MvpPaperButton.Icon.BACK);
        back.addActionListener(event -> showPage(audioReturn));
        page.place(back, 79, 215, 96, 20);
        return page;
    }

    // 가입과 로그인 입력 필드 및 버튼을 배치한다.
    private RoomMenuArt.PaperPage authPage() {
        var page = paperPage(RoomMenuArt.Decorations.LOGIN);
        page.place(title("로그인"), 76, 113, 140, 21);
        page.place(fieldLabel("아이디", usernameField), 79, 135, 134, 13);
        page.place(usernameField, 79, 149, 134, 17);
        page.place(fieldLabel("비밀번호", passwordField), 79, 168, 134, 13);
        page.place(passwordField, 79, 182, 134, 17);
        page.place(loginButton, 79, 202, 134, 20);
        var authSettings = button("설정", "authSettings", MvpPaperButton.Icon.SETTINGS);
        authSettings.addActionListener(event -> {
            if (current.stage() == RoomClientSession.Stage.CONNECTING) { disconnect(); }
            showPage(Page.CONNECTION);
        });
        page.place(authSettings, 79, 224, 40, 18);
        page.place(signupButton, 121, 224, 92, 18);
        page.place(authNotice, 76, 242, 140, 14);
        usernameField.setToolTipText("영문·숫자·밑줄 3~24자");
        passwordField.setToolTipText("8~128자");
        return page;
    }

    // 새 방의 이름을 입력하고 생성할 화면을 구성한다.
    private RoomMenuArt.PaperPage createPage() {
        var page = paperPage(RoomMenuArt.Decorations.NONE);
        page.place(title("방 만들기"), 76, 114, 140, 22);
        page.place(fieldLabel("방 이름", roomNameField), 79, 154, 134, 15);
        page.place(roomNameField, 79, 172, 134, 20);
        page.place(backButton("createBack"), 76, 225, 52, 20);
        page.place(createButton, 134, 225, 82, 20);
        return page;
    }

    // 방 검색, 목록, 새로고침, 참가 및 관전 버튼을 배치한다.
    private RoomMenuArt.PaperPage roomsPage() {
        var page = paperPage(RoomMenuArt.Decorations.ROOMS);
        page.place(title("방 참가"), 76, 114, 140, 21);
        page.place(fieldLabel("검색", searchField), 76, 138, 25, 17);
        searchField.setToolTipText("방 이름 또는 ID로 검색");
        refreshButton.setToolTipText("방 목록 새로고침 (F5)");
        page.place(searchField, 102, 138, 54, 17);
        page.place(refreshButton, 160, 138, 56, 17);

        JScrollPane scroll = new JScrollPane(roomTable, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER) {
            private static final long serialVersionUID = 1L;
            // 보이는 영역에 맞춰 방 목록 행 높이를 조절한다.
            @Override public void doLayout() {
                int rowHeight = Math.max(1, getHeight() / 2);
                if (roomTable.getRowHeight() != rowHeight) {
                    roomTable.setRowHeight(rowHeight);
                    roomTable.setFont(RoomMenuArt.FONT.deriveFont((float) Math.max(1, Math.round(rowHeight * 0.35f))));
                }
                super.doLayout();
            }
        };
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUI(new RoomScrollBarUI());
        scroll.getVerticalScrollBar().setOpaque(false);
        page.place(scroll, 76, 159, 140, 49);
        page.place(emptyRooms, 76, 173, 140, 20);
        page.place(roomCount, 77, 209, 92, 13);
        page.place(spectateButton, 172, 208, 44, 15);
        page.place(backButton("roomsBack"), 76, 225, 52, 20);
        page.place(joinButton, 134, 225, 82, 20);
        return page;
    }

    private static final class RoomScrollBarUI extends BasicScrollBarUI {
        // 방 목록에 놓일 스크롤바의 폭을 계산한다.
        @Override public Dimension getPreferredSize(JComponent bar) {
            int width = bar.getParent() instanceof JScrollPane pane ? pane.getWidth() / 17 : 0;
            return new Dimension(Math.max(6, width), 0);
        }

        // 스크롤바의 위쪽 버튼 자리를 숨긴다.
        @Override protected JButton createDecreaseButton(int orientation) { return hiddenArrow(); }
        // 스크롤바의 아래쪽 버튼 자리를 숨긴다.
        @Override protected JButton createIncreaseButton(int orientation) { return hiddenArrow(); }

        // 공간을 차지하지 않는 스크롤바 버튼을 만든다.
        private static JButton hiddenArrow() {
            JButton button = new JButton();
            button.setPreferredSize(new Dimension());
            button.setVisible(false);
            return button;
        }

        // 방 목록 스크롤바의 바탕을 그린다.
        @Override protected void paintTrack(Graphics g, JComponent c, Rectangle track) {
            g.setColor(RoomMenuArt.MUTED);
            g.fillRect(track.x + 1, track.y, track.width - 1, track.height);
            g.setColor(RoomMenuArt.INK);
            g.drawRect(track.x + 1, track.y, track.width - 2, track.height - 1);
        }

        // 방 목록 스크롤바에서 드래그하는 손잡이를 그린다.
        @Override protected void paintThumb(Graphics g, JComponent c, Rectangle thumb) {
            if (thumb.isEmpty() || !c.isEnabled()) { return; }
            g.setColor(isDragging || isThumbRollover() ? RoomMenuArt.CREAM : RoomMenuArt.PAPER);
            g.fillRect(thumb.x + 2, thumb.y + 1, thumb.width - 3, thumb.height - 2);
            g.setColor(RoomMenuArt.WINE);
            g.fillRect(thumb.x + 2, thumb.y + thumb.height - 3, thumb.width - 3, 2);
        }
    }

    // 받은 방 채팅을 대기실과 게임 화면으로 전달한다.
    private void showRoomChat(String playerId, String text) {
        String caption = session.chatName(playerId);
        lobbyChat.append(caption + " · " + text);
        if (gameScreen != null) { gameScreen.showChat(playerId, caption, text); }
    }

    private final class LobbyChat extends JPanel {
        private static final long serialVersionUID = 1L;
        private final JLabel channel = label("", 11, RoomMenuArt.CREAM, SwingConstants.LEFT);
        private final javax.swing.JTextArea history = new javax.swing.JTextArea();
        private final javax.swing.JScrollPane scroll = new javax.swing.JScrollPane(history);
        private final JTextField input = field("lobbyChatInput");
        private final RoomMenuArt.MenuButton list = button("명단", "lobbyMembers", MvpPaperButton.Icon.LIST);
        private final java.util.ArrayDeque<String> lines = new java.util.ArrayDeque<>();
        private final LobbyRoster roster = new LobbyRoster();
        private boolean showingMembers;

        // 대기실 채팅 내역, 입력창과 명단 버튼을 만든다.
        LobbyChat() {
            super(null);
            setVisible(false);
            setBackground(new Color(30, 26, 36));
            setBorder(javax.swing.BorderFactory.createLineBorder(RoomMenuArt.PAPER, 2));
            history.setEditable(false);
            history.setLineWrap(true);
            history.setBackground(getBackground());
            history.setForeground(RoomMenuArt.CREAM);
            scroll.setBorder(null);
            input.setToolTipText("Enter 전송 · /list 명단 · /w #태그 내용");
            input.addActionListener(event -> {
                if (session.sendChat(input.getText())) { input.setText(""); }
            });
            list.addActionListener(event -> {
                if (showingMembers) { hideMembers(); }
                else { session.sendChat("/list"); }
            });
            add(channel); add(scroll); add(roster); add(input); add(list);
        }

        // 대기실 채팅의 최근 일곱 줄을 보관하고 표시한다.
        void append(String line) {
            if (lines.size() == 7) { lines.removeFirst(); }
            lines.addLast(line);
            if (!showingMembers) { hideMembers(); }
            if (!isVisible() && activePage == Page.LOBBY) { lobbyChatButton.setText("대화 •"); }
        }

        // 서버가 보낸 대기실 참가자 명단을 채팅 영역에 표시한다.
        void showMembers(List<GameScreen.Member> members) {
            setVisible(true);
            showingMembers = true;
            list.setText("대화");
            scroll.setVisible(false);
            roster.rows = List.copyOf(members);
            roster.getAccessibleContext().setAccessibleDescription(members.toString());
            roster.setVisible(true);
            roster.repaint();
        }

        private final class LobbyRoster extends JPanel {
            private static final long serialVersionUID = 1L;
            private transient List<GameScreen.Member> rows = List.of();

            // 대기실 명단의 행 표시와 클릭 동작을 설정한다.
            LobbyRoster() {
                setName("lobbyRoster");
                setVisible(false);
                setOpaque(false);
                setToolTipText("상대를 클릭하면 귓속말을 보낼 수 있어요");
                setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
                addMouseListener(new MouseAdapter() {
                    // 명단에서 다른 참가자를 클릭하면 귓속말 입력을 준비한다.
                    @Override public void mouseClicked(MouseEvent event) {
                        int index = event.getY() / rowHeight() - 1;
                        if (index < 0 || index >= rows.size()) { return; }
                        var member = rows.get(index);
                        if (member.seat().equals(self())) { return; }
                        hideMembers();
                        input.setText("/w " + member.tag() + " ");
                        input.requestFocusInWindow();
                    }
                });
            }

            // 명단 화면 높이에서 한 행의 높이를 계산한다.
            private int rowHeight() { return Math.max(1, getHeight() / 7); }
            // 현재 세션이 쓰는 참가자 또는 관전자 ID를 반환한다.
            private String self() {
                if (current == null) { return ""; }
                return current.spectator() ? current.spectatorId() : current.selfPlayerId();
            }

            // 대기실 명단의 닉네임, 태그와 자리 정보를 그린다.
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = RoomMenuArt.pixelGraphics(graphics);
                try {
                    g.setFont(RoomMenuArt.FONT.deriveFont(Math.max(1f, Math.min(getWidth() / 31f, rowHeight() * 0.68f))));
                    MvpMemberTable.paint(g, rows, self(), 0, 0, getWidth(), rowHeight());
                } finally { g.dispose(); }
            }
        }

        // 명단을 닫고 대기실 채팅 내역으로 돌아간다.
        void hideMembers() {
            showingMembers = false;
            roster.setVisible(false);
            roster.rows = List.of();
            roster.getAccessibleContext().setAccessibleDescription(null);
            scroll.setVisible(true);
            list.setText("명단");
            history.setText(String.join("\n", lines));
            history.setCaretPosition(history.getDocument().getLength());
        }

        // 방 이동이나 퇴장 때 대기실 채팅 상태를 비운다.
        void reset() {
            setVisible(false);
            lobbyChatButton.setText("대화");
            lines.clear();
            input.setText("");
            hideMembers();
        }

        // 대기실 채팅 내역, 명단과 입력창을 패널 크기에 맞춰 배치한다.
        @Override public void doLayout() {
            int w = getWidth(), h = getHeight(), unit = Math.max(1, h / 16);
            var font = RoomMenuArt.FONT.deriveFont((float) unit);
            for (var component : List.of(channel, history, input, list)) { component.setFont(font); }
            channel.setBounds(unit, unit / 2, w / 2, 2 * unit);
            list.setBounds(w - 6 * unit, unit / 2, 5 * unit, 2 * unit);
            scroll.setBounds(unit, 3 * unit, w - 2 * unit, h - 6 * unit);
            roster.setBounds(scroll.getBounds());
            input.setBounds(unit, h - 5 * unit / 2, w - 2 * unit, 2 * unit);
        }
    }

    // 참가자 자리와 준비 및 채팅 버튼이 있는 대기실을 만든다.
    private RoomMenuArt.PaperPage lobbyPage() {
        var page = paperPage(RoomMenuArt.Decorations.LOBBY);
        placeVersion(page, "lobbyVersion");
        page.place(lobbyChatButton, 177, 115, 39, 17);
        page.place(lobbyChat, 264, 101, 280, 164);
        lobbyChatButton.addActionListener(event -> {
            lobbyChatButton.setText("대화");
            lobbyChat.setVisible(!lobbyChat.isVisible());
            if (lobbyChat.isVisible()) { lobbyChat.input.requestFocusInWindow(); }
        });
        page.place(lobbyTitle, 76, 114, 101, 22);
        page.place(lobbyName, 76, 136, 140, 12);
        page.place(selfSlot, 76, 149, 140, 32);
        page.place(teamSlot, 76, 183, 140, 32);
        page.place(gameStatus, 76, 215, 140, 12);
        page.place(leaveButton, 76, 227, 52, 20);
        page.place(readyButton, 134, 227, 82, 20);
        return page;
    }

    // 메뉴 페이지의 지정 영역에 클라이언트 버전을 배치한다.
    private static void placeVersion(RoomMenuArt.PaperPage page, String name) {
        var version = label("V" + GameClient.APP_VERSION, 9, Color.WHITE, SwingConstants.LEFT);
        version.setName(name);
        page.place(version, 9, 7, 76, 13);
    }

    // 실제 게임 화면을 담는 메뉴 페이지를 만든다.
    private JPanel gamePage(GameScreen screen) {
        JPanel page = new JPanel(new BorderLayout());
        page.setBackground(RoomMenuArt.BACKGROUND);
        page.add(screen.component(), BorderLayout.CENTER);
        leaveGameButton.setFont(RoomMenuArt.FONT.deriveFont(15f));
        if (screen.placeRoomAction(leaveGameButton)) { return page; }
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 4));
        footer.setOpaque(false);
        footer.add(leaveGameButton);
        page.add(footer, BorderLayout.SOUTH);
        return page;
    }

    // 메인 메뉴로 돌아가는 기본 버튼을 만든다.
    private RoomMenuArt.MenuButton backButton(String name) {
        return backButton(name, Page.HOME);
    }

    // 로그인 상태에 맞춰 돌아갈 화면을 고르는 버튼을 만든다.
    private RoomMenuArt.MenuButton backButton(String name, Page signedInPage) {
        var button = button("뒤로", name, MvpPaperButton.Icon.BACK);
        button.addActionListener(event -> {
            if (current.stage() == RoomClientSession.Stage.CONNECTING) { disconnect(); }
            showPage(current.stage() == RoomClientSession.Stage.ROOMS ? signedInPage : Page.AUTH);
        });
        return button;
    }

    // 로그인 상태에 따라 방 선택 흐름이나 인증 화면을 연다.
    private void openRoomFlow(Page target) {
        if (current.stage() == RoomClientSession.Stage.ROOMS) { showPage(target); }
    }

    // 현재 메뉴를 담은 게임 창을 닫는다.
    private void closeWindow() {
        Window window = SwingUtilities.getWindowAncestor(this);
        if (window != null) { window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING)); }
        else { disconnect(); }
    }

    // 돌아갈 페이지를 기억하고 도감 또는 보상을 연다.
    private void openBook(boolean rewards) {
        bookOrigin = activePage;
        bookPanel.showRewards(rewards);
        showPage(Page.CODEX);
    }

    // 활성 페이지를 바꾸고 필요한 화면 상태와 포커스를 갱신한다.
    private void showPage(Page page) {
        Page previousPage = activePage;
        if (activePage == page) { return; }
        if (page != Page.GAME) { clearGameEntry(); }
        if (activePage == Page.SHOP) { costumePreview.stopEntrance(); }
        if (activePage == Page.HOME && page == Page.SHOP) { costumePreview.playEntrance(); }
        if (activePage == Page.AUTH) {
            passwordField.setText("");
            authAfterConnect = null;
            recentAuth = null;
        }
        activePage = page;
        audio.music(page == Page.GAME ? ClientAudio.Track.DUNGEON : ClientAudio.Track.LOBBY);
        pages.show(content, page.name());
        updateAnimation();
        if (current != null) {
            renderStatus(current);
            if (page == Page.SHOP) { renderWardrobe(current); }
            if (page == Page.ACHIEVEMENTS) { renderAchievements(current); }
        }
        SwingUtilities.invokeLater(() -> {
            if (activePage != page) { return; }
            switch (page) {
                case HOME -> startCreate.requestFocusInWindow();
                case CONNECTION -> {
                    if (hostField.isEnabled()) { hostField.requestFocusInWindow(); }
                    else { disconnectButton.requestFocusInWindow(); }
                }
                case NICKNAME -> nickname.requestFocusInWindow();
                case AUTH -> usernameField.requestFocusInWindow();
                case CREATE -> roomNameField.requestFocusInWindow();
                case ROOMS -> searchField.requestFocusInWindow();
                case LOBBY -> readyButton.requestFocusInWindow();
                case SETTINGS -> (previousPage == Page.ACHIEVEMENTS ? achievementsTab : settingsSound).requestFocusInWindow();
                case AUDIO -> (musicVolume.less.isEnabled() ? musicVolume.less : musicVolume.more).requestFocusInWindow();
                case SHOP -> (hoodieRow.previous.isEnabled() ? hoodieRow.previous : shopBack).requestFocusInWindow();
                case CODEX -> bookBack.requestFocusInWindow();
                case ACHIEVEMENTS -> achievementsBack.requestFocusInWindow();
                case GAME -> focusActiveGame();
            }
        });
    }

    // 현재 페이지와 전환 상태에 따라 메뉴 애니메이션을 갱신한다.
    private void updateAnimation() {
        if (isShowing() && activePage != Page.GAME && gameEntry == GameEntry.NONE) { animation.start(); }
        else { animation.stop(); }
    }

    // 현재 전환 시점에 맞는 메뉴 램프 상태를 계산한다.
    private RoomMenuArt.Lamp menuLamp() {
        long now = System.nanoTime();
        if (gameEntry == GameEntry.DARKENING) {
            long elapsed = now - entryPhaseStartedAt;
            if (elapsed >= FADE_OUT_NANOS) { return RoomMenuArt.Lamp.OFF; }
            if (elapsed >= FADE_OUT_NANOS - RoomMenuArt.LampAnimation.DIM_NANOS) { return RoomMenuArt.Lamp.DIM; }
        }
        return lampAnimation.frame(now);
    }

    // 경기 상태에 따라 입장 연출을 시작하거나 메뉴로 돌아간다.
    private void updateMatchPage(boolean showGame) {
        if (showGame && activePage != Page.GAME) {
            if (gameEntry != GameEntry.NONE) { return; }
            showPage(Page.LOBBY);
            gameEntry = GameEntry.DARKENING;
            entryPhaseStartedAt = System.nanoTime();
            updateAnimation();
            gameEntryTimer.start();
            return;
        }
        if (!showGame) { clearGameEntry(); }
        showPage(showGame ? Page.GAME : Page.LOBBY);
    }

    // 경과 시간에 맞춰 게임 입장의 암전과 밝아짐을 진행한다.
    private void advanceGameEntry() {
        long now = System.nanoTime();
        long elapsed = now - entryPhaseStartedAt;
        switch (gameEntry) {
            case DARKENING -> {
                blackout = easedProgress(elapsed, FADE_OUT_NANOS);
                if (elapsed >= FADE_OUT_NANOS + BLACKOUT_HOLD_NANOS) {
                    gameEntry = GameEntry.REVEALING;
                    entryPhaseStartedAt = now;
                    showPage(Page.GAME);
                }
            }
            case REVEALING -> {
                blackout = 1f - easedProgress(elapsed, FADE_IN_NANOS);
                if (elapsed >= FADE_IN_NANOS) {
                    clearGameEntry();
                    focusActiveGame();
                }
            }
            case NONE -> { return; }
        }
        repaint();
    }

    // 전환 경과 시간을 부드러운 진행률로 바꾼다.
    private static float easedProgress(long elapsed, long duration) {
        float t = Math.clamp((float) elapsed / duration, 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    // 게임 입장 연출과 암전 상태를 초기화한다.
    private void clearGameEntry() {
        if (gameEntry == GameEntry.NONE) { return; }
        gameEntry = GameEntry.NONE;
        blackout = 0f;
        gameEntryTimer.stop();
        updateAnimation();
        repaint();
    }

    // 페이지 전환 연출을 덮어 그리는 중인지 확인한다.
    @Override protected boolean isPaintingOrigin() { return gameEntry != GameEntry.NONE; }

    // 메뉴와 게임 화면 위에 전환 암전 효과를 그린다.
    @Override protected void paintChildren(Graphics graphics) {
        super.paintChildren(graphics);
        if (blackout <= 0f) { return; }
        // Paint after the cards and controls so the whole client reaches black together.
        Graphics2D overlay = (Graphics2D) graphics.create();
        try {
            overlay.setComposite(AlphaComposite.SrcOver.derive(blackout));
            overlay.setColor(Color.BLACK);
            overlay.fillRect(0, 0, getWidth(), getHeight());
        } finally { overlay.dispose(); }
    }

    // 서버 연결 폼의 값으로 접속을 요청한다.
    private void connect() {
        try { session.connect(hostField.getText(), Integer.parseInt(portField.getText().strip()), fingerprint); }
        catch (NumberFormatException e) {
            authAfterConnect = null;
            authNotice.setText("서버 포트 확인");
            status.setForeground(ERROR);
            status.setText("포트는 1~65535 사이의 숫자로 입력하세요.");
        }
    }

    // 선택한 로그인 또는 가입 요청을 세션으로 전달한다.
    private void authenticate(AuthAction action) {
        if (current.busy()) { return; }
        recentAuth = action;
        if (current.stage() == RoomClientSession.Stage.DISCONNECTED) {
            authAfterConnect = action;
            connect();
            return;
        }
        char[] password = passwordField.getPassword();
        try { session.authenticate(action == AuthAction.SIGNUP, usernameField.getText().strip(), new String(password)); }
        finally { Arrays.fill(password, '\0'); }
    }

    // 비밀번호 입력을 비우고 서버 연결을 종료한다.
    public void disconnect() { passwordField.setText(""); session.disconnect(); }
    // 이 메뉴가 사용하는 방 클라이언트 세션을 반환한다.
    RoomClientSession session() { return session; }

    // 목록에서 선택한 방에 플레이어로 입장한다.
    private void joinSelected() {
        int row = roomTable.getSelectedRow();
        if (row >= 0 && row < roomModel.rooms.size() && joinButton.isEnabled()) { session.joinRoom(roomModel.rooms.get(row)); }
    }

    // 목록에서 선택한 방에 관전자로 입장한다.
    private void spectateSelected() {
        int row = roomTable.getSelectedRow();
        if (row >= 0 && row < roomModel.rooms.size() && spectateButton.isEnabled()) { session.spectateRoom(roomModel.rooms.get(row)); }
    }

    // 최신 세션 상태에 맞춰 메뉴와 게임 페이지를 갱신한다.
    private void render(RoomClientSession.View view) {
        RoomClientSession.Stage previous = current == null ? null : current.stage();
        List<RoomCodec.RoomInfo> previousRooms = current == null ? null : current.rooms();
        lampAnimation.setOn(!view.username().isEmpty(), System.nanoTime());
        boolean rosterChanged = current == null || !current.outfits().equals(view.outfits());
        boolean matchGoldChanged = current == null || current.matchGold() != view.matchGold();
        boolean pingChanged = current == null || current.pingMillis() != view.pingMillis()
                || !Objects.equals(current.roomId(), view.roomId());
        if (current == null || !Objects.equals(current.roomId(), view.roomId())) { lobbyChat.reset(); }
        else if (!current.names().equals(view.names())) { lobbyChat.hideMembers(); }
        lobbyChatButton.setEnabled(view.chatEnabled() && !view.busy());
        lobbyChat.channel.setText(view.spectator() ? "관전 대화" : "팀 대화");
        boolean saved = activePage == Page.NICKNAME && !firstNickname && current != null && current.busy()
                && !view.busy() && !view.error() && view.stage() == RoomClientSession.Stage.ROOMS;
        current = view;
        editName.setEnabled(view.profile() != null && !view.busy());
        saveName.setEnabled(!view.busy());
        nickname.setEnabled(!view.busy());
        cancelName.setEnabled(!view.busy());
        boolean idle = !view.busy();
        MatchStore.Wardrobe costumes = view.costumes();
        Codex nextBook = session.book();
        wardrobeMarks.setVisible(nextBook != null);
        achievementTitles.setVisible(nextBook != null);
        if (activePage == Page.CODEX) { bookPanel.refreshRewards(); }
        bookButton.setVisible(view.stage() == RoomClientSession.Stage.ROOMS && nextBook != null);
        if (nextBook != displayedBook) {
            if (displayedBook != null && nextBook != null && gameScreen != null && view.roomId() != null) {
                for (var entry : Codex.BOOK) {
                    if (!displayedBook.entries().containsKey(entry.id()) && nextBook.entries().containsKey(entry.id())) {
                        gameScreen.discoveryNotice(entry.name() + " 등록");
                    }
                }
                if (displayedBook.found() != nextBook.found()) {
                    for (var mark : PlayerOutfit.Mark.values()) {
                        int needed = Honors.required(mark);
                        if (displayedBook.found() < needed && nextBook.found() >= needed) {
                            gameScreen.discoveryNotice(mark.label + " 장식 해금");
                        }
                    }
                }
            }
            displayedBook = nextBook;
            bookPanel.updateBook(nextBook);
        }
        shopButton.setVisible(view.stage() == RoomClientSession.Stage.ROOMS && costumes != null);
        shopButton.setEnabled(shopButton.isVisible());
        if (activePage == Page.SHOP) { renderWardrobe(view); }
        if (activePage == Page.ACHIEVEMENTS) { renderAchievements(view); }
        if (gameScreen != null && rosterChanged) {
            roomFrames = java.util.concurrent.CompletableFuture.allOf(view.outfits().values().stream().distinct()
                    .map(gameScreen::prepareOutfit).toArray(java.util.concurrent.CompletableFuture<?>[]::new));
            if (!roomFrames.isDone()) {
                roomFrames.thenRun(() -> SwingUtilities.invokeLater(() -> render(current)));
            }
        }
        boolean disconnected = view.stage() == RoomClientSession.Stage.DISCONNECTED;
        boolean connecting = view.stage() == RoomClientSession.Stage.CONNECTING;
        if (disconnected) { authAfterConnect = null; }
        connectButton.setVisible(disconnected);
        disconnectButton.setVisible(!disconnected);
        disconnectButton.setText(connecting ? "연결 취소" : "연결 종료");
        hostField.setEnabled(disconnected);
        portField.setEnabled(disconnected);
        usernameField.setEnabled(idle);
        passwordField.setEnabled(idle);
        loginButton.setEnabled(idle);
        signupButton.setEnabled(idle);
        refreshButton.setEnabled(idle);
        createButton.setEnabled(idle);
        roomNameField.setEnabled(idle);
        // 재접속 중에도 나가기로 재시도를 멈출 수 있다.
        leaveButton.setEnabled(idle || view.reconnecting());
        leaveGameButton.setEnabled(idle || view.reconnecting());
        if (previousRooms != view.rooms()) { filterRooms(); }
        updateJoinButton();
        updateGameScreen(view);
        if (matchGoldChanged && gameScreen != null) { gameScreen.showMatchGold(view.matchGold()); }
        if (pingChanged && gameScreen != null && view.roomId() != null) { gameScreen.showPing(view.pingMillis()); }


        returnToLobby.stop();
        if (view.stage() == RoomClientSession.Stage.LOBBY) {
            boolean playing = false;
            if (gameScreen != null && roomFrames.isDone() && view.lobby() != null && view.game() != null) {
                if (view.game().game().phase().terminal()) {
                    int delay = activePage == Page.GAME || gameEntry != GameEntry.NONE
                            ? gameScreen.resultAnimationMillisRemaining() : 0;
                    if (delay > 0) {
                        playing = true;
                        returnToLobby.setInitialDelay(delay);
                        returnToLobby.start();
                    }
                } else {
                    playing = view.lobby().phase() == LobbySnapshot.Phase.PLAYING;
                }
            }
            if (!playing || activePage != Page.GAME) { renderLobby(view); }
            updateMatchPage(playing);
        } else if (view.stage() == RoomClientSession.Stage.NICKNAME) {
            if (activePage != Page.NICKNAME) { openNickname(); }
        } else if (view.stage() == RoomClientSession.Stage.ROOMS && activePage == Page.NICKNAME
                && firstNickname) {
            if (costumes != null || idle) { showPage(Page.HOME); }
        } else if (saved) {
            showPage(Page.SETTINGS);
        } else if (view.stage() == RoomClientSession.Stage.ROOMS && activePage == Page.AUTH) {
            // Login has already requested the account's wardrobe. Publish the home card and its button together.
            if (costumes != null || idle) { showPage(Page.HOME); }
        } else if (previous != null && previous != view.stage()) {
            if (previous == RoomClientSession.Stage.LOBBY) {
                selfSlot.setMember(null, null, false);
                teamSlot.setMember(null, null, false);
            }
            switch (view.stage()) {
                case DISCONNECTED -> { if (activePage != Page.CONNECTION) { showPage(Page.AUTH); } }
                case CONNECTING -> { }
                case AUTH -> showPage(Page.AUTH);
                case ROOMS -> showPage(Page.ROOMS);
                default -> throw new IllegalStateException("Unexpected menu state");
            }
        }
        renderStatus(view);
        if (view.stage() == RoomClientSession.Stage.AUTH && authAfterConnect != null) {
            AuthAction action = authAfterConnect;
            authAfterConnect = null;
            authenticate(action);
        }
    }

    // 현재 작업이나 오류에 맞는 상태 메시지를 표시한다.
    private void renderStatus(RoomClientSession.View view) {
        String message = "";
        if (view.error() || view.busy() || activePage == Page.CONNECTION
                || activePage == Page.AUTH && recentAuth == AuthAction.SIGNUP) {
            message = view.message();
        }
        boolean showAccount = switch (activePage) {
            case HOME, SHOP, CODEX, SETTINGS, AUDIO, ACHIEVEMENTS -> true;
            default -> false;
        };
        if (showAccount && !view.username().isEmpty()) {
            String account = view.username() + " · 로그인됨";
            if (view.profile() != null) { account += "   " + session.honors().display(view.profile().nickname()) + view.profile().tag(); }
            message = message.isEmpty() ? account : account + "\n" + message;
        }
        status.setForeground(view.error() ? ERROR : RoomMenuArt.CREAM);
        if (!message.equals(status.getText())) { status.setText(message); }
        status.setVisible(activePage != Page.GAME || !message.isEmpty());
        if (activePage == Page.AUTH) {
            String notice = "";
            if (view.error()) {
                notice = view.stage() == RoomClientSession.Stage.DISCONNECTED ? "서버 연결 실패"
                        : recentAuth == AuthAction.SIGNUP ? "회원가입 실패" : "로그인 실패";
            } else if (view.busy()) {
                notice = view.stage() == RoomClientSession.Stage.CONNECTING ? "서버 연결 중…"
                        : recentAuth == AuthAction.SIGNUP ? "회원가입 중…" : "로그인 중…";
            }
            authNotice.setText(notice);
        }
    }

    // 게임 페이지가 입력을 받을 수 있으면 포커스를 옮긴다.
    void focusActiveGame() {
        if (acceptsGameInput() && gameScreen != null && gameScreen.component().isShowing()) {
            gameScreen.component().requestFocusInWindow();
        }
    }

    // 전환이 끝나고 게임 페이지에서 조작할 수 있는지 확인한다.
    boolean acceptsGameInput() { return activePage == Page.GAME && gameEntry == GameEntry.NONE; }

    // 대기실 참가자 또는 관전자 상태를 화면에 반영한다.
    private void renderLobby(RoomClientSession.View view) {
        if (view.spectator()) { renderSpectatorLobby(view); return; }
        readyButton.setVisible(true);
        lobbyTitle.setText(view.roomId() + " 대기실");
        lobbyName.setText(view.roomName());
        lobbyName.setToolTipText("방 " + view.roomName());
        LobbySnapshot lobby = view.lobby();
        LobbySnapshot.Member self = null;
        LobbySnapshot.Member teammate = null;
        if (lobby != null) {
            for (LobbySnapshot.Member member : lobby.members()) {
                if (member.playerId().equals(view.selfPlayerId())) { self = member; }
                else { teammate = member; }
            }
        }
        var prepared = roomFrames.isDone() ? view.outfits() : java.util.Map.<String, PlayerOutfit>of();
        PlayerOutfit equipped = view.costumes() == null ? null : view.costumes().equipped().withMark(session.honors().mark());
        selfSlot.setIdentity(session, self, "나");
        teamSlot.setIdentity(session, teammate, "팀원");
        selfSlot.setMember(self, self == null ? null : prepared.getOrDefault(self.playerId(), equipped), view.wardrobe());
        teamSlot.setMember(teammate, teammate == null ? null : prepared.get(teammate.playerId()), view.wardrobe());
        boolean ready = self != null && self.ready();
        readyButton.setText(ready ? "준비 취소" : "준비");
        boolean rosterReady = !view.wardrobe() || teammate != null && lobby.members().stream()
                .allMatch(member -> view.outfits().containsKey(member.playerId()));
        readyButton.setEnabled(!view.busy() && roomFrames.isDone() && rosterReady && lobby != null && lobby.phase() == LobbySnapshot.Phase.WAITING);
        if (lobby != null && lobby.phase() == LobbySnapshot.Phase.PLAYING) {
            gameStatus.setText("경기 진행 중");
        } else if (view.game() != null && view.game().game().phase().terminal()) {
            gameStatus.setText(switch (view.game().game().phase()) {
                case CLEARED -> "스테이지 클리어";
                case FAILED -> "경기 종료";
                default -> "경기 취소";
            });
        } else {
            gameStatus.setText(teammate == null ? "팀원 대기 중"
                    : !rosterReady || !roomFrames.isDone() ? "캐릭터 외형 준비 중" : "둘 다 준비하면 시작");
        }
    }

    /** 관전자는 두 참가자를 순서대로 보여 주고 준비 버튼을 숨긴다. */
    private void renderSpectatorLobby(RoomClientSession.View view) {
        lobbyTitle.setText(view.roomId() + " 관전");
        lobbyName.setText(view.roomName());
        lobbyName.setToolTipText("방 " + view.roomName());
        LobbySnapshot lobby = view.lobby();
        List<LobbySnapshot.Member> members = lobby == null ? List.of() : lobby.members();
        var prepared = roomFrames.isDone() ? view.outfits() : java.util.Map.<String, PlayerOutfit>of();
        MemberSlot[] slots = {selfSlot, teamSlot};
        for (int i = 0; i < slots.length; i++) {
            LobbySnapshot.Member member = i < members.size() ? members.get(i) : null;
            slots[i].setIdentity(session, member, "참가자");
            slots[i].setMember(member, member == null ? null : prepared.get(member.playerId()), view.wardrobe());
        }
        readyButton.setVisible(false);
        gameStatus.setText(lobby != null && lobby.phase() == LobbySnapshot.Phase.PLAYING ? "관전 중 · 경기 진행"
                : view.game() != null && view.game().game().phase().terminal() ? "관전 중 · 경기 종료"
                : "관전 중 · 참가자 준비 대기");
    }

    private transient java.util.Map<String, PlayerOutfit> screenOutfits;

    // 현재 장착한 외형을 메뉴에 있는 부기에 그린다.
    private boolean paintMenuOutfit(Graphics2D graphics) {
        if (gameScreen == null || current == null || current.costumes() == null) { return false; }
        PlayerOutfit outfit = current.costumes().equipped().withMark(session.honors().mark());
        if (outfit.equals(PlayerOutfit.DEFAULT)) { return false; }
        BoogiMenuArt.paintOutfit(graphics, gameScreen, outfit);
        return true;
    }

    // 키보드로 후드와 등껍질 선택 행을 바꾼다.
    private void moveCostumePart(int direction) {
        if (activePage != Page.SHOP || !current.styles()) { return; }
        CostumePart[] parts = CostumePart.values();
        costumePart = parts[Math.floorMod(costumePart.ordinal() + direction, parts.length)];
        renderWardrobe(current);
        (costumePart == CostumePart.HOODIE ? hoodieRow : shellRow).previous.requestFocusInWindow();
    }

    // 현재 선택한 외형 항목의 이전 또는 다음 색으로 이동한다.
    private void cycleCostume(int direction) {
        var row = costumePart == CostumePart.HOODIE ? hoodieRow : shellRow;
        (direction < 0 ? row.previous : row.next).doClick(0);
    }

    // 지정한 부위의 선택을 바꾸고 외형 미리보기를 갱신한다.
    private void cycleCostume(CostumePart part, int direction) {
        if (activePage != Page.SHOP || current.costumes() == null || !current.wardrobe()) { return; }
        var costumes = current.costumes();
        var style = selectedStyle(costumes.equipped());
        costumePart = part;
        switch (part) {
            case HOODIE -> {
                var options = PlayerOutfit.Hoodie.values();
                if (canCycleHoodie(current, costumes)) {
                    int count = current.styles() ? options.length : 2;
                    var hoodie = options[Math.floorMod(style.hoodie().ordinal() + direction, count)];
                    draftStyle = new PlayerOutfit.Body(hoodie, style.shell());
                }
            }
            case SHELL -> {
                if (current.styles()) {
                    var options = PlayerOutfit.Shell.values();
                    int count = current.wardrobeFormat() == RoomCodec.WardrobeFormat.SHELLS ? options.length : 2;
                    var shell = options[Math.floorMod(style.shell().ordinal() + direction, count)];
                    draftStyle = new PlayerOutfit.Body(style.hoodie(), shell);
                }
            }
        }
        renderWardrobe(current);
    }

    // 현재 계정과 옷장 형식에서 후드를 바꿀 수 있는지 확인한다.
    private static boolean canCycleHoodie(RoomClientSession.View view, MatchStore.Wardrobe costumes) {
        return view.styles() || costumes.mintOwned() || view.achievements() != null;
    }

    // 임시 선택이 있으면 그 값을 치장 화면에 표시한다.
    private PlayerOutfit.Body selectedStyle(PlayerOutfit equipped) { return draftStyle == null ? equipped.body() : draftStyle; }

    // 보유 외형, 현재 선택과 장착 상태를 치장 화면에 반영한다.
    private void renderWardrobe(RoomClientSession.View view) {
        MatchStore.Wardrobe costumes = view.costumes();
        if (costumes == null) { return; }
        PlayerOutfit equipped = costumes.equipped();
        var style = selectedStyle(equipped);
        costumePreview.showOutfit(new PlayerOutfit(equipped.crown(), style, equipped.rewards(), session.honors().mark()));
        boolean editable = view.wardrobe() && view.stage() == RoomClientSession.Stage.ROOMS;
        hoodieRow.render(style.hoodie() == PlayerOutfit.Hoodie.BASIC ? "기본" : style.hoodie().label,
                costumePart == CostumePart.HOODIE, editable && canCycleHoodie(view, costumes));
        shellRow.render(switch (style.shell()) {
            case BASIC -> "기본";
            case GREEN -> "초록";
            case BLACK -> "검정";
        }, costumePart == CostumePart.SHELL, editable && view.styles());
        boolean blackSelected = style.shell() == PlayerOutfit.Shell.BLACK;
        var blackShell = MatchStore.Item.BLACK_SHELL;
        boolean unlocked = costumes.owns(blackShell) || blackShell.unlocked(view.achievements());
        boolean supported = view.wardrobeFormat().supports(blackShell);
        applyStyle.setEnabled(editable && !view.busy() && !style.equals(equipped.body())
                && (!blackSelected || supported && unlocked));
        applyStyle.setToolTipText(blackSelected && !unlocked ? "개인 몬스터 처치 25마리로 해금" : null);
    }

    // 업적 진척과 보상 외형 미리보기를 갱신한다.
    private void renderAchievements(RoomClientSession.View view) {
        MatchStore.Achievements stats = view.achievements();
        MatchStore.Wardrobe costumes = view.costumes();
        if (costumes != null) {
            PlayerOutfit equipped = costumes.equipped();
            rewardPreview.setCaption(previewedReward == null ? "미리보기" : previewedReward.label + " 미리보기");
            rewardPreview.showOutfit(previewedReward == null ? equipped : withReward(equipped, previewedReward));
        }
        for (var goal : MatchStore.Goal.values()) {
            boolean known = stats != null && (!goal.team() || view.teamStats());
            String count = known ? Long.toString(goal.count(stats)) : "—";
            String unit = switch (goal) {
                case TEAM_KILLS, PERSONAL_KILLS -> "마리";
                default -> "회";
            };
            goalCounts[goal.ordinal()].setText(count + " / " + goal.target + unit);
            MatchStore.Item item = goal.reward();
            var action = goalActions[goal.ordinal()];
            boolean owned = costumes != null && costumes.owns(item);
            boolean available = known && item.unlocked(stats);
            action.setText(owned ? (costumes.wears(item) ? "해제" : "착용") : available ? "해금" : "잠김");
            action.setEnabled(costumes != null && view.wardrobe() && view.wardrobeFormat().supports(item)
                    && (owned || available) && !view.busy() && view.stage() == RoomClientSession.Stage.ROOMS);
            var preview = goalPreviews[goal.ordinal()];
            preview.setSelected(item == previewedReward);
            preview.setEnabled(costumes != null && gameScreen != null);
        }
    }

    // 지정한 보상 아이템을 장착한 미리보기 외형을 만든다.
    private static PlayerOutfit withReward(PlayerOutfit outfit, MatchStore.Item item) {
        var body = item == MatchStore.Item.BLACK_SHELL
                ? new PlayerOutfit.Body(outfit.hoodie(), PlayerOutfit.Shell.BLACK) : outfit.body();
        var equipped = outfit.rewards();
        var rewards = new PlayerOutfit.Rewards(equipped.goldenPaper() || item == MatchStore.Item.GOLDEN_PAPER,
                equipped.violetAura() || item == MatchStore.Item.VIOLET_AURA,
                equipped.starSteps() || item == MatchStore.Item.STAR_STEPS);
        return new PlayerOutfit(outfit.crown() || item == MatchStore.Item.CROWN, body, rewards);
    }

    // 방과 경기 상태를 실제 게임 화면에 전달한다.
    private void updateGameScreen(RoomClientSession.View view) {
        if (gameScreen == null) { return; }
        if (screenRoom != null && !screenRoom.equals(view.roomId())) {
            gameScreen.leaveRoom(); screenRoom = null; screenLobby = null; screenGame = null;
            screenChatEnabled = false;
            screenSignals = false;
            screenPresence = 0;
        }
        if (view.roomId() != null && screenRoom == null) {
            screenRoom = view.roomId();
            if (view.spectator()) { gameScreen.spectateRoom(view.spectatorId()); }
            else { gameScreen.enterRoom(view.selfPlayerId(), input -> acceptsGameInput() && session.sendInput(input)); }
        }
        if (screenRoom != null) { gameScreen.showNames(view.names()); }
        if (view.lobby() != null && !view.lobby().equals(screenLobby)) {
            screenLobby = view.lobby(); gameScreen.showLobby(screenLobby);
        }
        if (screenOutfits != view.outfits() && roomFrames.isDone()) {
            screenOutfits = view.outfits();
            gameScreen.showOutfits(screenOutfits);
        }
        if (roomFrames.isDone() && view.game() != null && view.game() != screenGame) { screenGame = view.game(); gameScreen.showGame(screenGame); }
        if (view.chatEnabled() && !screenChatEnabled) {
            screenChatEnabled = true;
            gameScreen.enableChat(text -> acceptsGameInput() && session.sendChat(text));
        }
        if (view.roomId() == null) { return; }
        if (view.teamEvents() && !view.spectator() && !screenSignals) {
            screenSignals = true;
            gameScreen.enableSignals(kind -> acceptsGameInput() && session.sendSignal(kind));
        }
        if (view.presence().version() != screenPresence) {
            screenPresence = view.presence().version();
            gameScreen.showPresence(view.presence().seconds());
        }
        gameScreen.showConnectionNotice(view.reconnecting()
                ? "연결이 끊겼습니다 · 다시 연결하는 중 (" + view.reconnectSeconds() + "초)" : null);
    }

    // 검색 조건에 맞는 방만 목록에 남기고 기존 선택을 복원한다.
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
        emptyRooms.setText(query.isEmpty() ? "등록된 방 없음" : "검색 결과 없음");
        roomCount.setVisible(!roomModel.rooms.isEmpty());
        updateJoinButton();
    }

    // 선택한 방 상태에 따라 입장과 관전 버튼을 활성화한다.
    private void updateJoinButton() {
        int row = roomTable.getSelectedRow();
        boolean selectable = current != null && current.stage() == RoomClientSession.Stage.ROOMS && !current.busy()
                && row >= 0 && row < roomModel.rooms.size();
        RoomCodec.RoomInfo room = selectable ? roomModel.rooms.get(row) : null;
        joinButton.setEnabled(room != null && canJoin(room));
        boolean watch = current != null && current.teamSupported() && gameScreen != null && gameScreen.supportsSpectating();
        spectateButton.setVisible(watch);
        spectateButton.setEnabled(watch && room != null && room.members() > 0);
    }

    // 빈자리가 있고 대기 중인 방인지 확인한다.
    private static boolean canJoin(RoomCodec.RoomInfo room) {
        return room.members() < 2 && room.phase() == LobbySnapshot.Phase.WAITING;
    }

    // 픽셀 스프라이트와 메뉴 효과음이 있는 버튼을 만든다.
    private RoomMenuArt.MenuButton button(String text, String name, MvpPaperButton.Icon art) {
        var button = new RoomMenuArt.MenuButton(text, name, art);
        button.addActionListener(event -> audio.play(MvpSound.MENU));
        return button;
    }

    // 지정한 글꼴 크기와 색, 정렬을 적용한 라벨을 만든다.
    private static JLabel label(String text, float size, Color color, int align) {
        JLabel label = new JLabel(text, align);
        label.putClientProperty("html.disable", Boolean.TRUE);
        label.setFont(RoomMenuArt.FONT.deriveFont(size));
        label.setForeground(color);
        return label;
    }

    // 메뉴 제목에 사용할 가운데 정렬 라벨을 만든다.
    private static JLabel title(String text) {
        return label(text, 16, RoomMenuArt.INK, SwingConstants.CENTER);
    }

    // 입력 필드와 연결된 설명 라벨을 만든다.
    private static JLabel fieldLabel(String text, JTextField field) {
        JLabel label = label(text, 11, RoomMenuArt.INK, SwingConstants.LEFT);
        label.setLabelFor(field);
        field.getAccessibleContext().setAccessibleName(text);
        return label;
    }

    // 공통 스타일을 적용한 메뉴 텍스트 입력창을 만든다.
    private static JTextField field(String name) {
        JTextField field = new JTextField();
        field.setName(name);
        styleField(field);
        return field;
    }

    // 입력창 글꼴, 색과 포커스 테두리를 설정한다.
    private static void styleField(JTextField field) {
        field.setFont(RoomMenuArt.FONT.deriveFont(11f));
        field.setForeground(RoomMenuArt.INK);
        field.setBackground(RoomMenuArt.PAPER);
        field.setCaretColor(RoomMenuArt.WINE);
        field.setSelectionColor(RoomMenuArt.WINE);
        field.setSelectedTextColor(RoomMenuArt.CREAM);
        field.setDisabledTextColor(RoomMenuArt.MUTED);
        field.setBorder(fieldBorder(RoomMenuArt.MUTED));
        field.addFocusListener(new FocusAdapter() {
            // 입력창에 포커스가 들어오면 테두리를 강조한다.
            @Override public void focusGained(FocusEvent event) { field.setBorder(fieldBorder(RoomMenuArt.WINE)); }
            // 입력창에서 포커스가 빠지면 기본 테두리로 되돌린다.
            @Override public void focusLost(FocusEvent event) { field.setBorder(fieldBorder(RoomMenuArt.MUTED)); }
        });
    }

    // 입력창의 바깥 선과 안쪽 여백을 구성한다.
    private static Border fieldBorder(Color color) {
        return BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(color),
                BorderFactory.createEmptyBorder(1, 6, 1, 6));
    }

    private final class RoomTable extends JTable {
        private static final long serialVersionUID = 1L;

        // 방 목록 테이블의 접근성, 선택과 행 렌더링을 설정한다.
        RoomTable() {
            super(roomModel);
            setName("roomTable");
            getAccessibleContext().setAccessibleName("방 목록");
            setTableHeader(null);
            setOpaque(false);
            setShowGrid(false);
            setIntercellSpacing(new Dimension());
            setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            setToolTipText("");
            setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
                private static final long serialVersionUID = 1L;
                // 방 목록 셀의 값과 선택 상태를 표시한다.
                @Override public Component getTableCellRendererComponent(JTable table, Object value,
                        boolean selected, boolean focused, int row, int column) {
                    super.getTableCellRendererComponent(table, value, selected, focused, row, column);
                    putClientProperty("html.disable", Boolean.TRUE);
                    setText(value.toString());
                    setOpaque(false);
                    setForeground(canJoin(roomModel.rooms.get(row))
                            ? (column == 3 ? RoomMenuArt.GREEN : RoomMenuArt.INK) : RoomMenuArt.MUTED);
                    setBorder(BorderFactory.createEmptyBorder(0, column == 0 ? getRowHeight() / 2 : 2, 0, 2));
                    setHorizontalAlignment(column == 0 ? SwingConstants.LEFT : SwingConstants.CENTER);
                    return this;
                }
            });
            int[] widths = {88, 28, 35, 59};
            for (int i = 0; i < widths.length; i++) { getColumnModel().getColumn(i).setPreferredWidth(widths[i]); }
        }

        // 커서가 가리키는 방의 정보를 툴팁에 표시한다.
        @Override public String getToolTipText(MouseEvent event) {
            int row = rowAtPoint(event.getPoint());
            return row < 0 ? null : "방 " + roomModel.rooms.get(row).name();
        }

        // 방 목록의 행에 메뉴 스프라이트와 줄 색을 그린다.
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = RoomMenuArt.pixelGraphics(graphics);
            try {
                for (int i = 0; i < getRowCount(); i++) {
                    Rectangle row = getCellRect(i, 0, true);
                    row.width = getWidth();
                    int state = canJoin(roomModel.rooms.get(i)) ? (isRowSelected(i) ? 1 : 0) : 2;
                    RoomMenuArt.roomRow(g, state, row);
                }
            } finally { g.dispose(); }
            super.paintComponent(graphics);
        }
    }

    private final class VolumeRow {
        final ClientVolume.Channel channel;
        final JLabel caption, value;
        final RoomMenuArt.MenuButton less, more;

        // 볼륨 채널의 값과 증감 버튼을 준비한다.
        VolumeRow(ClientVolume.Channel channel, String id, String text) {
            this.channel = channel;
            caption = label(text, 10, RoomMenuArt.INK, SwingConstants.LEFT);
            value = label("", 10, RoomMenuArt.INK, SwingConstants.CENTER);
            value.setName(id + "Value");
            less = button("<", id + "Less", MvpPaperButton.Icon.NONE);
            more = button(">", id + "More", MvpPaperButton.Icon.NONE);
            less.getAccessibleContext().setAccessibleName(text + " 줄이기");
            more.getAccessibleContext().setAccessibleName(text + " 키우기");
            less.addActionListener(event -> change(-10));
            more.addActionListener(event -> change(10));
            for (var arrow : List.of(less, more)) {
                arrow.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, 0), "less");
                arrow.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, 0), "more");
                arrow.getActionMap().put("less", clickAction(less));
                arrow.getActionMap().put("more", clickAction(more));
            }
            refresh();
        }

        // 키 입력으로 지정한 볼륨 버튼을 누를 동작을 만든다.
        private javax.swing.Action clickAction(RoomMenuArt.MenuButton target) {
            return new AbstractAction() {
                private static final long serialVersionUID = 1L;
                // 연결된 볼륨 버튼을 실행한다.
                @Override public void actionPerformed(ActionEvent e) { target.doClick(0); }
            };
        }

        // 채널 볼륨을 조절하고 표시와 포커스를 갱신한다.
        private void change(int delta) {
            audio.volume.change(channel, delta);
            boolean refocus = less.isFocusOwner() || more.isFocusOwner();
            refresh();
            if (refocus && (!less.isEnabled() || !more.isEnabled())) {
                (less.isEnabled() ? less : more).requestFocusInWindow();
            }
        }

        // 현재 볼륨과 조절 가능한 버튼 상태를 표시한다.
        private void refresh() {
            int percent = audio.volume.get(channel);
            value.setText(percent + "%");
            value.getAccessibleContext().setAccessibleName(caption.getText() + " " + percent + "%");
            less.setEnabled(percent > 0);
            more.setEnabled(percent < 100);
        }

        // 음량 라벨과 증감 버튼을 해당 행에 배치한다.
        void place(RoomMenuArt.PaperPage page, int y) {
            page.place(caption, 78, y, 54, 19);
            page.place(less, 133, y, 20, 19);
            page.place(value, 154, y, 39, 19);
            page.place(more, 194, y, 20, 19);
        }
    }

    private final class CostumeRow {
        final JLabel title;
        final JLabel option = label("", 10, RoomMenuArt.INK, SwingConstants.CENTER);
        final RoomMenuArt.MenuButton previous;
        final RoomMenuArt.MenuButton next;

        // 후드나 등껍질 선택 행의 라벨과 버튼을 만든다.
        CostumeRow(String name, String id) {
            title = label(name, 10, RoomMenuArt.INK, SwingConstants.LEFT);
            option.setName(id + "Option");
            previous = button("<", id + "Previous", MvpPaperButton.Icon.NONE);
            next = button(">", id + "Next", MvpPaperButton.Icon.NONE);
            previous.getAccessibleContext().setAccessibleName("이전 " + name);
            next.getAccessibleContext().setAccessibleName("다음 " + name);
        }

        // 선택 항목과 사용 가능한 버튼을 행에 표시한다.
        void render(String selection, boolean active, boolean enabled) {
            option.setText(selection);
            title.setForeground(active ? RoomMenuArt.WINE : RoomMenuArt.INK);
            previous.setSelected(active && enabled);
            next.setSelected(active && enabled);
            previous.setEnabled(enabled);
            next.setEnabled(enabled);
        }
    }

    private static final class MemberSlot extends JPanel {
        private static final long serialVersionUID = 1L;
        private final transient GameScreen screen;
        private transient PlayerOutfit outfit;
        private String playerId;
        private String nickname = "빈 자리";
        private String detail = "";
        private boolean waitingForOutfit;
        private int state = 2;

        // 대기실의 한 참가자 자리와 외형 미리보기를 준비한다.
        MemberSlot(String name, GameScreen screen) {
            super(null);
            this.screen = screen;
            setName(name);
            setOpaque(false);
        }

        // 자리의 닉네임과 역할, 태그 표시를 설정한다.
        void setIdentity(RoomClientSession session, LobbySnapshot.Member member, String role) {
            if (member == null) {
                nickname = "빈 자리";
                detail = "";
                setToolTipText(null);
                return;
            }
            String seat = member.playerId();
            nickname = session.nickname(seat);
            String title = session.title(seat);
            detail = title.isEmpty() ? role : role + " · " + title;
            setToolTipText(detail + "   " + nickname + session.tag(seat));
        }

        // 참가자의 준비 상태와 장착 외형을 자리에 반영한다.
        void setMember(LobbySnapshot.Member member, PlayerOutfit preparedOutfit, boolean supportsOutfits) {
            if (member == null) { setToolTipText(null); }
            state = member == null ? 2 : member.ready() ? 1 : 0;
            String nextPlayer = member == null ? null : member.playerId();
            waitingForOutfit = supportsOutfits && nextPlayer != null && preparedOutfit == null;
            if (!waitingForOutfit || !java.util.Objects.equals(nextPlayer, playerId)) {
                outfit = nextPlayer != null && !supportsOutfits && preparedOutfit == null ? PlayerOutfit.DEFAULT : preparedOutfit;
            }
            playerId = nextPlayer;
            String caption = member == null ? "빈 자리" : getToolTipText() + "   " + readyText();
            getAccessibleContext().setAccessibleName(caption);
            repaint();
        }

        // 현재 자리의 준비 상태를 화면 문구로 바꾼다.
        private String readyText() { return state == 1 ? "준비 완료" : "준비 전"; }

        // 대기실 자리 배경과 부기의 외형, 닉네임을 그린다.
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = RoomMenuArt.pixelGraphics(graphics);
            try {
                int w = getWidth(), h = getHeight();
                if (w <= 0 || h <= 0) { return; }
                float scale = h / 32f;
                RoomMenuArt.playerSlot(g, state, w, h, screen == null && !waitingForOutfit);
                if (screen != null && outfit != null) {
                    screen.paintOutfitPreview(g, outfit, false, h/2, h*29/32, h/79.0);
                }
                int x = h + Math.round(2*scale), end = w - Math.round(5*scale);
                g.setColor(RoomMenuArt.INK);
                g.setFont(RoomMenuArt.FONT.deriveFont(12*scale));
                MvpNameText.draw(g, state == 2 ? "빈 자리" : nickname, x, Math.round((state == 2 ? 20 : 14)*scale), end-x);
                if (state != 2) {
                    g.setFont(RoomMenuArt.FONT.deriveFont(9*scale));
                    int statusX = end - g.getFontMetrics().stringWidth(readyText());
                    g.setColor(RoomMenuArt.MUTED);
                    MvpNameText.draw(g, detail, x, Math.round(26*scale), statusX-x-Math.round(3*scale));
                    g.setColor(state == 1 ? RoomMenuArt.GREEN : RoomMenuArt.MUTED);
                    g.drawString(readyText(), statusX, Math.round(26*scale));
                }
            } finally { g.dispose(); }
        }
    }

    private static final class RoomTableModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private transient List<RoomCodec.RoomInfo> rooms = List.of();
        private final String[] columns = {"방 이름", "방 ID", "인원", "상태"};
        // 방 목록에 표시할 행 개수를 반환한다.
        @Override public int getRowCount() { return rooms.size(); }
        // 방 목록에 표시할 열 개수를 반환한다.
        @Override public int getColumnCount() { return columns.length; }
        // 방 목록의 열 제목을 반환한다.
        @Override public String getColumnName(int column) { return columns[column]; }
        // 지정한 행과 열에 표시할 방 정보를 반환한다.
        @Override public Object getValueAt(int row, int column) {
            RoomCodec.RoomInfo room = rooms.get(row);
            return switch (column) {
                case 0 -> room.name();
                case 1 -> room.roomId();
                case 2 -> room.members() + "/2";
                default -> room.phase() == LobbySnapshot.Phase.PLAYING ? "진행 중" : room.members() == 2 ? "정원 마감" : "대기 중";
            };
        }
    }
}
