import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.KeyboardFocusManager;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.text.JTextComponent;

/** A가 검증한 상태를 표시하고 GameInputSink로만 입력을 전달하는 B의 게임 화면. */
public final class MvpGameScreen implements GameScreen {
    // 동봉한 Windows Java 21에서는 16 ms 대기가 약 31 ms로 반올림된다. 한 타이머 주기 안에 깨운다.
    private static final int FRAME_DELAY_MS = System.getProperty("os.name", "").startsWith("Windows") ? 14 : 16;
    private static final long MOVE_INTERVAL = MvpGameRules.TICK_NANOS;
    private static final long ATTACK_INTERVAL = 150_000_000L;
    private static final int ARENA_SIDE_MARGIN = 32;
    private static final int ARENA_HEADROOM = 74;
    private static final int CHAT_HEADROOM = 69;
    private static final int ARENA_FOOTROOM = 18;
    private static final double ROOM_ZOOM = 1.30;
    private static final double MAP_ZOOM = 2.0;
    private static final int CHAT_HISTORY_SIZE = 7;
    private static final int CHAT_VISIBLE_LINES = 2;
    private static final String CONTROL_HINT = "W A S D  이동     ↑ ↓ ← →  공격";
    private static final String SPECTATOR_HINT = "관전 중  ·  조작 없이 경기를 봅니다";
    private static final long SIGNAL_COOLDOWN = 600_000_000L;
    private static final long RECONNECTED_NOTICE_NANOS = 2_500_000_000L;
    private static final Color BACKGROUND = new Color(25, 42, 46);
    private static final Color LIGHT = new Color(234, 236, 219);
    private static final Color HUD_LINE = new Color(121, 92, 85);
    private static final Color MUTED = new Color(220, 201, 183);
    private final JPanel root = new GamePanel();
    private final JPanel roomActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    private final Arena canvas = new Arena();
    private final JLabel selfLabel = label("selfLabel", "내 플레이어 —");
    private final JLabel pingLabel = label("pingLabel", "");
    private final JLabel stageLabel = label("stageLabel", "STAGE —");
    private final JLabel matchGoldLabel = label("matchGoldLabel", "경기 골드 0");
    private final JLabel potionLabel = label("potionLabel", "포션 0");
    private final JLabel healthLabel = label("healthLabel", "체력 —");
    private final JLabel phaseLabel = label("phaseLabel", "게임 대기 중");
    private final JLabel lobbyLabel = label("lobbyLabel", "");
    private final JLabel inputLabel = label("inputLabel", "");
    private final JLabel dungeonLabel = label("dungeonLabel", "");
    private final JLabel controls = label("controls", "");
    private final JLabel movementKeys = label("movementKeys", CONTROL_HINT);
    private final JTextField chatInput = new JTextField();
    private final Footer footer = new Footer();
    private final ArrayDeque<String> chatHistory = new ArrayDeque<>(CHAT_HISTORY_SIZE);
    private final MvpGamePresentation presentation = new MvpGamePresentation();
    private final MvpStageDescent descent = new MvpStageDescent();
    private final java.util.function.Consumer<MvpSound> sound;
    private final MvpDamageFeedback damage = new MvpDamageFeedback(java.util.concurrent.ThreadLocalRandom.current()::nextBoolean);
    private boolean paintedVignette;
    private final MvpSprites sprites;
    private final java.awt.Font damageFont;
    private final java.awt.Font descentFont;
    private final MvpArenaRenderer renderer;
    private final LinkedHashSet<Integer> held = new LinkedHashSet<>();
    private final LongSupplier clock;
    private final boolean animate;
    private final Timer timer;
    private String self;
    private String roomId;
    private GameInputSink input;
    private Predicate<String> chatSender;
    private LobbySnapshot lobby;
    private VerifiedSnapshot latest;
    private MvpDungeonView dungeon;
    private boolean expandedMap;
    private boolean mapKeyHeld;
    private long lastMove;
    private long lastAttack;
    private long matchGold;
    private long itemHintUntil;
    private boolean spectating;
    private Predicate<TeamSignal.Kind> signalSender;
    private long lastSignal = Long.MIN_VALUE;
    private java.util.Map<String, Integer> awayPlayers = java.util.Map.of();
    private String connectionNotice;
    private long reconnectedUntil;

    public MvpGameScreen() { this(System::nanoTime, true); }

    /** 검사는 시간을 직접 진행하며 Swing 타이머 없이 동일한 입력·보간 경로를 호출한다. */
    MvpGameScreen(LongSupplier clock, boolean animate) { this(clock, animate, new MvpSprites()); }

    MvpGameScreen(LongSupplier clock, boolean animate, MvpSprites sprites) {
        this(clock, animate, sprites, effect -> { });
    }

    MvpGameScreen(LongSupplier clock, boolean animate, MvpSprites sprites, java.util.function.Consumer<MvpSound> sound) {
        requireEdt();
        this.sound = Objects.requireNonNull(sound);
        this.clock = Objects.requireNonNull(clock);
        this.animate = animate;
        this.sprites = Objects.requireNonNull(sprites);
        damageFont = sprites.font(16);
        descentFont = sprites.font(25);
        renderer = new MvpArenaRenderer(sprites);
        root.setName("mvpGameScreen");
        root.setBackground(BACKGROUND);
        root.setBorder(BorderFactory.createEmptyBorder(4, 12, 3, 12));
        root.setPreferredSize(new Dimension(1040, 826));
        root.setMinimumSize(new Dimension(760, 560));
        root.setFocusable(true);
        root.setFocusTraversalKeysEnabled(false);
        JLabel title = label("gameTitle", "The Binding of Boogi");
        title.setFont(sprites.font(18));
        selfLabel.setFont(sprites.font(12));
        selfLabel.setForeground(new Color(72, 222, 190));
        pingLabel.setFont(sprites.font(12));
        pingLabel.setForeground(MUTED);
        pingLabel.setToolTipText("서버 왕복 지연 시간");
        pingLabel.setVisible(false);
        roomActions.setOpaque(false);
        roomActions.add(selfLabel);
        roomActions.add(pingLabel);
        JPanel status = new JPanel(new java.awt.GridBagLayout());
        status.setOpaque(false);
        matchGoldLabel.setIcon(sprites.hudArt().coin());
        matchGoldLabel.setIconTextGap(3);
        healthLabel.setIconTextGap(4);
        potionLabel.setVisible(false);
        potionLabel.setToolTipText("Q · 회복 포션 사용 (체력 +" + MvpGameModule.SHOP_HEAL + ")");
        for (JLabel item : new JLabel[] {stageLabel, healthLabel, matchGoldLabel, potionLabel, phaseLabel, dungeonLabel, lobbyLabel}) {
            item.setFont(sprites.font(12));
            item.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, HUD_LINE),
                    BorderFactory.createEmptyBorder(0, 7, 0, 7)));
            status.add(item);
        }
        JPanel header = new HudHeader(title, status);
        styleSection(header, "gameStatusBar");
        root.add(header, BorderLayout.NORTH);
        canvas.setName("gameArena");
        canvas.setFocusable(true);
        canvas.setFocusTraversalKeysEnabled(false);
        root.add(canvas, BorderLayout.CENTER);
        JPanel dock = new JPanel(new BorderLayout(8, 0));
        dock.setOpaque(false);
        JPanel keys = new HudPanel(new java.awt.GridLayout(2, 1, 0, 2));
        styleSection(keys, "gameControlPanel");
        movementKeys.setFont(sprites.font(14));
        controls.setForeground(MUTED);
        keys.add(movementKeys);
        keys.add(controls);
        dock.add(keys, BorderLayout.WEST);
        styleSection(footer, "gameChatPanel");
        footer.setFont(sprites.font(13));
        controls.setFont(sprites.font(12));
        inputLabel.setFont(sprites.font(11));
        inputLabel.setForeground(new Color(247, 188, 81));
        JLabel chatKey = label("chatKey", "Enter  채팅");
        chatKey.setFont(sprites.font(12));
        footer.add(chatKey, BorderLayout.WEST);
        inputLabel.setVisible(false);
        dock.add(inputLabel, BorderLayout.EAST);
        chatInput.setName("gameChatInput");
        chatInput.setFont(footer.getFont());
        chatInput.setBackground(new Color(35, 28, 35));
        chatInput.setForeground(LIGHT);
        chatInput.setCaretColor(LIGHT);
        chatInput.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(HUD_LINE),
                BorderFactory.createEmptyBorder(2, 6, 2, 6)));
        chatInput.getAccessibleContext().setAccessibleName("게임 채팅");
        chatInput.setToolTipText("Enter로 채팅 입력 및 전송");
        chatInput.setVisible(false);
        chatInput.addActionListener(event -> submitChat());
        chatInput.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "close-chat");
        chatInput.getActionMap().put("close-chat", new AbstractAction() {
            private static final long serialVersionUID = 1L;
            @Override public void actionPerformed(ActionEvent event) { root.requestFocusInWindow(); }
        });
        footer.add(chatInput, BorderLayout.CENTER);
        footer.setVisible(false);
        dock.add(footer, BorderLayout.CENTER);
        root.add(dock, BorderLayout.SOUTH);
        bindKeys();
        FocusAdapter focus = new FocusAdapter() {
            @Override public void focusLost(FocusEvent event) { clearInput(true); closeMap(); }
        };
        canvas.addFocusListener(focus); root.addFocusListener(focus);
        timer = new Timer(FRAME_DELAY_MS, ignored -> pulse());
        root.addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) == 0) { return; }
            if (root.isShowing() && self != null && animate) { timer.start(); }
            else { clearInput(true); closeMap(); timer.stop(); }
        });
    }

    @Override public JComponent component() { return root; }

    @Override public boolean placeRoomAction(JComponent action) {
        action.setPreferredSize(new Dimension(action.getPreferredSize().width, 30));
        roomActions.add(action, roomActions.getComponentZOrder(pingLabel));
        return true;
    }

    private static void styleSection(JPanel section, String name) {
        section.setName(name);
        section.setOpaque(false);
        section.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
    }

    @Override
    public void enterRoom(String selfPlayerId, GameInputSink sink) {
        requireEdt();
        ContractIds.player(selfPlayerId);
        Objects.requireNonNull(sink);
        leaveRoom();
        self = selfPlayerId;
        input = sink;
        selfLabel.setText("내 플레이어 " + self);
        lastMove = lastAttack = clock.getAsLong();
        if (animate && root.isShowing()) { timer.start(); }
    }

    @Override public boolean supportsSpectating() { return true; }

    /** 관전자는 자기 캐릭터와 입력 없이 공개 상태만 본다. */
    @Override
    public void spectateRoom(String spectatorId) {
        requireEdt();
        if (spectatorId == null || !spectatorId.matches("S[1-9][0-9]{0,8}")) {
            throw new IllegalArgumentException("Invalid spectator ID");
        }
        leaveRoom();
        self = spectatorId;
        spectating = true;
        selfLabel.setText("관전 중 " + self);
        movementKeys.setText(SPECTATOR_HINT);
        updateControls();
        if (animate && root.isShowing()) { timer.start(); }
    }

    @Override
    public void enableSignals(Predicate<TeamSignal.Kind> send) {
        requireEdt();
        signalSender = Objects.requireNonNull(send);
        updateControls();
    }

    @Override
    public void showSignal(TeamSignal signal) {
        requireEdt();
        Objects.requireNonNull(signal);
        if (self == null) { return; }
        renderer.showSignal(signal, clock.getAsLong());
        log(signal.playerId() + " 신호 · " + signal.kind().label);
        if (!signal.playerId().equals(self)) { sound.accept(MvpSound.MENU); }
        root.repaint();
    }

    @Override
    public void showPresence(java.util.Map<String, Integer> awaySeconds) {
        requireEdt();
        if (self == null) { return; }
        for (var entry : awaySeconds.entrySet()) {
            if (!awayPlayers.containsKey(entry.getKey())) {
                log(entry.getKey() + " 연결 끊김 · " + entry.getValue() + "초 안에 돌아오면 이어서 진행");
            }
        }
        for (String playerId : awayPlayers.keySet()) {
            if (awaySeconds.containsKey(playerId)) { continue; }
            boolean seated = lobby != null && lobby.members().stream().anyMatch(member -> member.playerId().equals(playerId));
            log(playerId + (seated ? " 다시 연결됨" : " 재접속 시간 초과"));
        }
        awayPlayers = java.util.Map.copyOf(awaySeconds);
        renderer.showPresence(awayPlayers, clock.getAsLong());
        root.repaint();
    }

    @Override
    public void showConnectionNotice(String notice) {
        requireEdt();
        if (Objects.equals(notice, connectionNotice)) { return; }
        long now = clock.getAsLong();
        if (notice != null) {
            clearInput(false);
            closeMap();
            reconnectedUntil = 0;
        } else if (self != null) {
            reconnectedUntil = now + RECONNECTED_NOTICE_NANOS;
        }
        connectionNotice = notice;
        root.repaint();
    }

    private String banner(long now) {
        if (connectionNotice != null) { return connectionNotice; }
        return reconnectedUntil != 0 && now < reconnectedUntil ? "다시 연결되었습니다 · 경기를 이어서 진행합니다" : null;
    }

    private void log(String line) {
        if (chatHistory.size() == CHAT_HISTORY_SIZE) { chatHistory.removeFirst(); }
        chatHistory.addLast(line);
        footer.repaint();
    }

    @Override
    public void showLobby(LobbySnapshot next) {
        requireEdt();
        Objects.requireNonNull(next);
        if (self == null) { return; }
        if (roomId != null && !roomId.equals(next.roomId())) { clearGame(); }
        roomId = next.roomId();
        lobby = next;
        if (lobby.phase() == LobbySnapshot.Phase.WAITING) { clearInput(true); closeMap(); }
        lobbyLabel.setText(lobby.phase() == LobbySnapshot.Phase.PLAYING ? "" : lobby.members().stream()
                .map(member -> member.playerId() + (member.ready() ? " 준비" : " 대기")).collect(Collectors.joining("  /  ")));
        updateLabels();
        root.repaint();
    }

    @Override
    public void showGame(VerifiedSnapshot next) {
        showGameState(next, MvpDungeonView.from(next.game()));
    }

    /** 화면 검사에서 게임과 지도 사본을 별도로 주입한다. */
    public void showDungeon(VerifiedSnapshot next, MvpDungeonView view) {
        Objects.requireNonNull(next); Objects.requireNonNull(view);
        if (view.tick() != next.game().tick() || view.stageId() != next.game().stageId()) {
            throw new IllegalArgumentException("Dungeon and game snapshots must describe the same tick and stage");
        }
        showGameState(next, view);
    }

    private void showGameState(VerifiedSnapshot next, MvpDungeonView nextDungeon) {
        requireEdt();
        Objects.requireNonNull(next);
        if (self == null || roomId != null && !roomId.equals(next.roomId())) { return; }
        if (latest != null && latest.matchId().equals(next.matchId())
                && (next.game().tick() < latest.game().tick() || next.sequence() < latest.sequence()
                    || next.game().tick() == latest.game().tick() && next.sequence() == latest.sequence())) { return; }
        if (latest != null && latest.matchId().equals(next.matchId()) && dungeon != null && nextDungeon != null
                && nextDungeon.roomVisit() < dungeon.roomVisit()) { return; }
        boolean roomChanged = latest == null || !latest.matchId().equals(next.matchId())
                || latest.game().stageId() != next.game().stageId()
                || (dungeon == null) != (nextDungeon == null)
                || dungeon != null && nextDungeon != null && dungeon.roomVisit() != nextDungeon.roomVisit();
        long now = clock.getAsLong();
        boolean bossDefeated = !roomChanged && nextDungeon != null && dungeon != null
                && nextDungeon.currentRoom().kind() == DungeonLayout.Kind.BOSS
                && nextDungeon.currentRoom().cleared() && !dungeon.currentRoom().cleared()
                && next.game().monsters().isEmpty();
        descent.accept(latest != null && latest.matchId().equals(next.matchId()) ? latest.game() : null,
                next.game(), self, now);
        if (roomChanged || latest.game().phase() != next.game().phase()) {
            clearInput(false);
            closeMap();
            presentation.reset();
            if (bossDefeated) {
                renderer.resetForBossClear(now);
            } else if (roomChanged || renderer.bossDefeatMillisRemaining(now) == 0) { renderer.reset(); }
        } else if (bossDefeated) { renderer.resetForBossClear(now); }
        if (latest != null && latest.matchId().equals(next.matchId()) && latest.game().phase() == GameSnapshot.Phase.RUNNING
                && (next.game().phase() == GameSnapshot.Phase.TRANSITION || next.game().stageId() > latest.game().stageId())) {
            sound.accept(MvpSound.STAIRS);
        }
        if (roomChanged) { damage.reset(); }
        else {
            damage.accept(latest.game(), next.game(), self, now, sound);
            playItemAndShotSounds(latest.game(), next.game());
        }
        latest = next;
        dungeon = nextDungeon;
        updateControls();
        roomId = next.roomId();
        if (!canPlay()) { clearInput(false); }
        presentation.accept(next.game(), now, dungeon == null ? MvpRoomTemplate.OPEN : dungeon.currentRoom().template());
        renderer.accept(next.game(), self, now);
        updateLabels();
        if (!timer.isRunning()) { root.repaint(); }
    }

    private void playItemAndShotSounds(GameSnapshot before, GameSnapshot after) {
        if (before.phase() != GameSnapshot.Phase.RUNNING || after.phase() != GameSnapshot.Phase.RUNNING) { return; }
        var previous = localPlayer();
        if (previous != null) {
            for (var player : after.players()) {
                if (!player.playerId().equals(self)) { continue; }
                if (player.gold() > previous.gold()) { sound.accept(MvpSound.COIN); }
                if (player.hp() > previous.hp()) { sound.accept(MvpSound.HEAL); }
                break;
            }
        }
        for (var bullet : after.bullets()) {
            if (bullet.ownerId().equals(self) && before.bullets().stream().noneMatch(b -> b.entityId().equals(bullet.entityId()))) {
                sound.accept(MvpSound.SHOT);
                break;
            }
        }
    }

    @Override
    public int resultAnimationMillisRemaining() {
        requireEdt();
        long now = clock.getAsLong();
        return Math.max(renderer.bossDefeatMillisRemaining(now), damage.vignetteMillis(now));
    }

    @Override
    public void enableChat(Predicate<String> send) {
        requireEdt();
        chatSender = Objects.requireNonNull(send);
        chatInput.setVisible(true);
        footer.setVisible(true);
        footer.setBorder(BorderFactory.createEmptyBorder(CHAT_VISIBLE_LINES * footer.lineHeight() + 6, 10, 5, 10));
        footer.setToolTipText("");
        updateControls();
        root.revalidate();
        root.repaint();
    }

    @Override
    public void showChat(String playerId, String text) {
        requireEdt();
        if (chatSender == null) { return; }
        if (chatHistory.size() == CHAT_HISTORY_SIZE) { chatHistory.removeFirst(); }
        chatHistory.addLast(playerId + ": " + text);
        renderer.showChat(playerId, text, clock.getAsLong());
        root.repaint();
    }

    @Override public java.util.concurrent.CompletableFuture<Void> prepareOutfit(PlayerOutfit outfit) {
        return sprites.prepare(outfit);
    }

    @Override public void paintOutfitPreview(Graphics2D g, PlayerOutfit outfit, boolean rear, int x, int feet, double scale) {
        renderer.paintOutfitPreview(g, outfit, rear, x, feet, scale);
    }

    @Override public void showOutfits(java.util.Map<String, PlayerOutfit> players) {
        requireEdt();
        renderer.setOutfits(players);
        root.repaint();
    }

    @Override public void showMatchGold(long gold) {
        requireEdt();
        matchGold = gold;
        matchGoldLabel.setText("경기 골드 " + gold);
    }

    @Override public void showPing(long millis) {
        requireEdt();
        pingLabel.setText(millis < 0 ? "(-- ms)" : "(" + millis + " ms)");
        pingLabel.setVisible(true);
    }

    private void submitChat() {
        String text = chatInput.getText().strip();
        if (text.isEmpty() || chatSender != null && chatSender.test(text)) {
            chatInput.setText("");
            root.requestFocusInWindow();
        }
    }

    private boolean inShop() { return dungeon != null && dungeon.currentRoom().kind() == DungeonLayout.Kind.SHOP; }

    private GameSnapshot.Player localPlayer() {
        return latest == null ? null : latest.game().players().stream().filter(p -> p.playerId().equals(self)).findFirst().orElse(null);
    }

    private void updateControls() {
        boolean exitOpen = dungeon != null && latest != null && dungeon.stageExitOpen(latest.game().phase());
        var player = localPlayer();
        boolean inventory = player != null && player.potions() >= 0;
        if (spectating) {
            controls.setText(dungeon == null ? "" : "Tab  지도");
            return;
        }
        String hints = dungeon == null ? "" : "Tab  지도    " + (exitOpen ? "문으로 돌아가기 · 계단으로 내려가기" : "열린 문으로 이동");
        if (inventory) { hints += "    Q  포션 사용"; }
        if (inShop()) {
            hints += inventory ? "    E  포션 구매" : "    E  체력 +" + MvpGameModule.SHOP_HEAL + " (" + MvpGameModule.HEAL_PRICE + " G)";
        }
        if (signalSender != null) { hints += "    1 여기로 · 2 도와줘 · 3 집중"; }
        controls.setText(hints.strip());
    }

    @Override
    public void leaveRoom() {
        requireEdt();
        clearInput(true);
        timer.stop();
        showMatchGold(0);
        pingLabel.setVisible(false);
        self = null; roomId = null; input = null; lobby = null;
        chatSender = null;
        spectating = false;
        signalSender = null;
        lastSignal = Long.MIN_VALUE;
        awayPlayers = java.util.Map.of();
        connectionNotice = null;
        reconnectedUntil = 0;
        renderer.clearTeam();
        movementKeys.setText(CONTROL_HINT);
        chatHistory.clear();
        renderer.clearChat();
        renderer.setOutfits(java.util.Map.of());
        chatInput.setText("");
        chatInput.setVisible(false);
        footer.setVisible(false);
        footer.setBorder(null);
        footer.setToolTipText(null);
        clearGame();
        updateControls();
        selfLabel.setText("내 플레이어 —");
        lobbyLabel.setText("");
        updateLabels();
        root.repaint();
    }

    private void clearGame() {
        clearInput(false);
        closeMap();
        latest = null; dungeon = null; presentation.reset(); renderer.reset(); damage.reset(); descent.reset();
    }

    private void bindKeys() {
        for (boolean release : new boolean[] {false, true}) {
            KeyStroke stroke = KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0, release);
            String action = release ? "map-key-up" : "toggle-map";
            root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(stroke, action);
            root.getInputMap(JComponent.WHEN_FOCUSED).put(stroke, action);
            root.getActionMap().put(action, new AbstractAction() {
                private static final long serialVersionUID = 1L;
                @Override public void actionPerformed(ActionEvent event) {
                    if (release) { mapKeyHeld = false; return; }
                    if (mapKeyHeld) { return; }
                    mapKeyHeld = true;
                    if (textEntryFocused()) { return; }
                    if (expandedMap) { closeMap(); mapKeyHeld = true; }
                    else if (dungeon != null && (canPlay() || spectating && latest != null)) {
                        clearInput(true);
                        expandedMap = true;
                        renderer.expandedMap(true);
                        root.repaint();
                    }
                }
            });
        }
        KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
        root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(escape, "close-map");
        root.getInputMap(JComponent.WHEN_FOCUSED).put(escape, "close-map");
        root.getActionMap().put("close-map", new AbstractAction() {
            private static final long serialVersionUID = 1L;
            @Override public void actionPerformed(ActionEvent event) { closeMap(); }
        });
        KeyStroke enter = KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0);
        root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(enter, "open-chat");
        root.getInputMap(JComponent.WHEN_FOCUSED).put(enter, "open-chat");
        root.getActionMap().put("open-chat", new AbstractAction() {
            private static final long serialVersionUID = 1L;
            @Override public void actionPerformed(ActionEvent event) {
                if (chatSender == null) { return; }
                clearInput(true);
                chatInput.requestFocusInWindow();
            }
        });
        TeamSignal.Kind[] kinds = TeamSignal.Kind.values();
        for (int index = 0; index < kinds.length; index++) {
            TeamSignal.Kind kind = kinds[index];
            String name = "signal-" + kind.name();
            for (int key : new int[] {KeyEvent.VK_1 + index, KeyEvent.VK_NUMPAD1 + index}) {
                KeyStroke stroke = KeyStroke.getKeyStroke(key, 0);
                root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(stroke, name);
                root.getInputMap(JComponent.WHEN_FOCUSED).put(stroke, name);
            }
            root.getActionMap().put(name, new AbstractAction() {
                private static final long serialVersionUID = 1L;
                @Override public void actionPerformed(ActionEvent event) { signalKey(kind); }
            });
        }
        for (int key : new int[] {KeyEvent.VK_W, KeyEvent.VK_A, KeyEvent.VK_S, KeyEvent.VK_D,
                KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_E, KeyEvent.VK_Q}) {
            for (boolean release : new boolean[] {false, true}) {
                String name = "mvp-" + key + (release ? "-release" : "-press");
                KeyStroke stroke = KeyStroke.getKeyStroke(key, 0, release);
                root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(stroke, name);
                root.getInputMap(JComponent.WHEN_FOCUSED).put(stroke, name);
                root.getActionMap().put(name, new AbstractAction() {
                    private static final long serialVersionUID = 1L;
                    @Override public void actionPerformed(ActionEvent event) { keyChanged(key, release); }
                });
            }
        }
    }

    private void closeMap() {
        expandedMap = false;
        mapKeyHeld = false;
        renderer.expandedMap(false);
        root.repaint();
    }

    boolean mapExpanded() { return expandedMap; }

    private void keyChanged(int key, boolean release) {
        if (!canPlay() || textEntryFocused()) { clearInput(true); return; }
        boolean changed = release ? held.remove(key) : held.add(key);
        if (!changed) { return; } // OS의 키 반복 속도로 입력이 늘지 않는다.
        long now = clock.getAsLong();
        if (key == KeyEvent.VK_E || key == KeyEvent.VK_Q) {
            if (!release) { itemKey(key, now); }
            return;
        }
        if (movementKey(key)) {
            send(movement());
            lastMove = now;
        } else {
            GameInput.Attack attack = attack();
            if (attack != null) {
                send(attack);
                lastAttack = now;
            }
        }
        updateInputPose();
    }

    /** 쓰러진 뒤에도 보낼 수 있다. 서버도 별도로 빈도를 제한한다. */
    private void signalKey(TeamSignal.Kind kind) {
        if (textEntryFocused() || signalSender == null || spectating || connectionNotice != null || latest == null
                || latest.game().phase() != GameSnapshot.Phase.RUNNING) { return; }
        long now = clock.getAsLong();
        if (lastSignal != Long.MIN_VALUE && now - lastSignal < SIGNAL_COOLDOWN) { return; }
        if (kind == TeamSignal.Kind.FOCUS && latest.game().monsters().stream().noneMatch(monster -> monster.hp() > 0)) {
            hint("집중할 몬스터가 없습니다", now);
            return;
        }
        lastSignal = now;
        if (!signalSender.test(kind)) { hint("신호를 보낼 수 없습니다", now); }
    }

    private void hint(String text, long now) {
        itemHintUntil = now + 1_600_000_000L;
        inputLabel.setText(text);
        inputLabel.setVisible(true);
    }

    private void itemKey(int key, long now) {
        var player = localPlayer();
        if (player == null || player.hp() == 0) { return; }
        String hint;
        if (key == KeyEvent.VK_E) {
            if (!inShop()) { return; }
            if (player.potions() < 0) { send(new GameInput.BuyHeal()); return; }
            if (Math.max(matchGold, player.gold()) >= MvpGameModule.HEAL_PRICE) { send(new GameInput.BuyPotion()); return; }
            hint = "골드 부족 · " + MvpGameModule.HEAL_PRICE + " G 필요";
        } else {
            if (player.potions() < 0) { return; }
            if (player.potions() == 0) { hint = "포션이 없습니다"; }
            else if (player.hp() == player.maxHp()) { hint = "체력이 가득 찼습니다"; }
            else { send(new GameInput.UsePotion()); return; }
        }
        hint(hint, now);
    }

    /** 표시 타이머와 별개로 이동과 공격 요청의 최대 갱신 빈도를 제한한다. */
    void pulse() {
        requireEdt();
        if (itemHintUntil != 0 && clock.getAsLong() >= itemHintUntil) { itemHintUntil = 0; inputLabel.setVisible(false); }
        if (!canPlay() || textEntryFocused()) { clearInput(true); }
        else {
            long now = clock.getAsLong();
            GameInput.Move move = movement();
            if ((move.dx() != 0 || move.dy() != 0) && now - lastMove >= MOVE_INTERVAL) {
                send(move);
                lastMove = now;
            }
            GameInput.Attack attack = attack();
            if (attack != null && now - lastAttack >= ATTACK_INTERVAL) {
                send(attack);
                lastAttack = now;
            }
        }
        boolean vignette = damage.vignetteMillis(clock.getAsLong()) > 0;
        if (vignette || paintedVignette) { root.repaint(); } else { canvas.repaint(); }
        paintedVignette = vignette;
    }

    private boolean send(GameInput message) {
        if (input != null && input.send(message)) {
            if (itemHintUntil == 0) { inputLabel.setVisible(false); }
            return true;
        }
        clearInput(false);
        inputLabel.setText("입력을 전달할 수 없습니다");
        inputLabel.setVisible(true);
        return false;
    }

    private void clearInput(boolean sendStop) {
        GameInput.Move move = movement();
        boolean wasMoving = move.dx() != 0 || move.dy() != 0;
        held.clear();
        itemHintUntil = 0;
        updateInputPose();
        if (sendStop && wasMoving && input != null) { input.send(new GameInput.Move(0, 0)); }
        inputLabel.setVisible(false);
    }

    private boolean canPlay() {
        return !expandedMap && input != null && connectionNotice == null && latest != null && lobby != null && lobby.phase() == LobbySnapshot.Phase.PLAYING
                && latest.game().phase() == GameSnapshot.Phase.RUNNING
                && latest.game().players().stream().anyMatch(player -> player.playerId().equals(self) && player.hp() > 0);
    }

    private void updateInputPose() {
        GameInput.Move move = movement();
        GameInput.Attack aim = attack();
        long now = clock.getAsLong();
        presentation.movement(self, move.dx(), move.dy(), dungeon == null ? MvpRoomTemplate.OPEN : dungeon.currentRoom().template(), now);
        renderer.localInput(self, move.dx(), move.dy(), aim == null ? null
                : MvpPlayerAnimation.Facing.of(aim.dx(), aim.dy()), now);
    }

    private GameInput.Move movement() {
        return new GameInput.Move((held.contains(KeyEvent.VK_D) ? 1 : 0) - (held.contains(KeyEvent.VK_A) ? 1 : 0),
                (held.contains(KeyEvent.VK_S) ? 1 : 0) - (held.contains(KeyEvent.VK_W) ? 1 : 0));
    }

    private GameInput.Attack attack() {
        int key = 0;
        for (int pressed : held) {
            if (pressed == KeyEvent.VK_UP || pressed == KeyEvent.VK_DOWN || pressed == KeyEvent.VK_LEFT || pressed == KeyEvent.VK_RIGHT) { key = pressed; }
        }
        return switch (key) {
            case KeyEvent.VK_UP -> new GameInput.Attack(0, -1);
            case KeyEvent.VK_DOWN -> new GameInput.Attack(0, 1);
            case KeyEvent.VK_LEFT -> new GameInput.Attack(-1, 0);
            case KeyEvent.VK_RIGHT -> new GameInput.Attack(1, 0);
            default -> null;
        };
    }

    private static boolean movementKey(int key) {
        return key == KeyEvent.VK_W || key == KeyEvent.VK_A || key == KeyEvent.VK_S || key == KeyEvent.VK_D;
    }

    private static boolean textEntryFocused() {
        return KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof JTextComponent;
    }

    private void updateLabels() {
        GameSnapshot game = latest == null ? null : latest.game();
        stageLabel.setText(game == null ? "STAGE —" : "STAGE " + game.stageId());
        MvpDungeonView.Room room = dungeon == null ? null : dungeon.currentRoom();
        dungeonLabel.setText(room == null ? "" : room.label()
                + (room.cleared() ? (room.kind().combat() ? " · 정리 완료" : " · 문 열림") : " · 문 잠김"));
        var player = localPlayer();
        healthLabel.setText(player == null ? "체력 —" : "체력 " + player.hp() + " / " + player.maxHp());
        healthLabel.setIcon(player == null ? null : sprites.hudArt().shells(player.hp(), player.maxHp()));
        potionLabel.setVisible(player != null && player.potions() >= 0);
        if (potionLabel.isVisible()) { potionLabel.setText("포션 " + player.potions()); }
        phaseLabel.setText(game == null ? "게임 대기 중" : switch (game.phase()) {
            case RUNNING -> "플레이 중";
            case TRANSITION -> "다음 스테이지 준비 중";
            case CLEARED -> "클리어";
            case FAILED -> "전원 쓰러짐";
            case ABORTED -> "경기 취소";
        });
        dungeonLabel.setVisible(room != null);
        lobbyLabel.setVisible(!lobbyLabel.getText().isEmpty());
    }

    GameSnapshot displayedGame() { return presentation.frame(clock.getAsLong()); }

    MvpPlayerAnimation.Pose displayedPose(String playerId) {
        if (latest == null) { return null; }
        return latest.game().players().stream().filter(player -> player.playerId().equals(playerId))
                .map(player -> renderer.playerPose(player, self, latest.game().phase(), clock.getAsLong())).findFirst().orElse(null);
    }

    private static JLabel label(String name, String text) {
        JLabel label = new JLabel(text); label.setName(name); label.setForeground(LIGHT); return label;
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) { throw new IllegalStateException("Use MvpGameScreen on the EDT"); }
    }

    private class HudPanel extends JPanel {
        private static final long serialVersionUID = 1L;
        private transient java.awt.image.BufferedImage surface;

        HudPanel(java.awt.LayoutManager layout) { super(layout); }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (getWidth() <= 0 || getHeight() <= 0) { return; }
            if (surface == null || getWidth() != surface.getWidth() || getHeight() != surface.getHeight()) {
                surface = sprites.hudArt().panel(getWidth(), getHeight());
            }
            g.drawImage(surface, 0, 0, null);
        }
    }

    private final class HudHeader extends HudPanel {
        private static final long serialVersionUID = 1L;
        private final JLabel title;
        private final JPanel status;

        HudHeader(JLabel title, JPanel status) {
            super(null);
            this.title = title;
            this.status = status;
            add(title); add(status); add(roomActions);
        }

        private boolean twoRows(int width) {
            return width < title.getPreferredSize().width + status.getPreferredSize().width + roomActions.getPreferredSize().width + 42;
        }

        @Override public Dimension getPreferredSize() {
            int top = Math.max(30, roomActions.getPreferredSize().height);
            return new Dimension(0, top + 8 + (twoRows(root.getWidth() - 24) ? status.getPreferredSize().height + 4 : 0));
        }

        @Override public void doLayout() {
            int right = roomActions.getPreferredSize().width;
            int titleWidth = title.getPreferredSize().width;
            int height = Math.max(30, roomActions.getPreferredSize().height);
            title.setBounds(9, 4, titleWidth, height);
            roomActions.setBounds(getWidth() - right - 2, 4, right, height);
            boolean wrap = twoRows(getWidth());
            int left = wrap ? 9 : titleWidth + 21;
            status.setBounds(left, wrap ? height + 6 : 4, status.getPreferredSize().width,
                    wrap ? status.getPreferredSize().height : height);
        }
    }

    private final class Footer extends HudPanel {
        private static final long serialVersionUID = 1L;

        private Footer() { super(new BorderLayout(10, 0)); }

        private int lineHeight() { return getFontMetrics(getFont()).getHeight(); }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (chatHistory.isEmpty()) { return; }
            g.setFont(getFont());
            g.setColor(LIGHT);
            FontMetrics metrics = g.getFontMetrics();
            int visible = Math.min(CHAT_VISIBLE_LINES, chatHistory.size());
            int hidden = chatHistory.size() - visible;
            int y = (CHAT_VISIBLE_LINES - visible) * lineHeight() + metrics.getAscent() + 4;
            for (String line : chatHistory) {
                if (hidden > 0) { hidden--; continue; }
                g.drawString(MvpArenaRenderer.fitChatLine(metrics, line, getWidth() - 24), 12, y);
                y += lineHeight();
            }
        }

        @Override public String getToolTipText(MouseEvent event) {
            if (chatHistory.isEmpty() || event.getY() < 0 || event.getY() >= CHAT_VISIBLE_LINES * lineHeight()) { return null; }
            return chatHistory.stream().map(line -> line.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"))
                    .collect(Collectors.joining("<br>", "<html>", "</html>"));
        }
    }

    private final class GamePanel extends JPanel {
        private static final long serialVersionUID = 1L;
        private GamePanel() { super(new BorderLayout(0, 4)); }
        @Override protected void paintChildren(Graphics g) {
            super.paintChildren(g);
            damage.paintCorners((Graphics2D) g, getWidth(), getHeight(), clock.getAsLong());
        }
    }

    private final class Arena extends JComponent {
        private static final long serialVersionUID = 1L;

        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setColor(BACKGROUND); g.fillRect(0, 0, getWidth(), getHeight());
                long now = clock.getAsLong();
                GameSnapshot world = presentation.frame(now);
                MvpRoomGrid.Size room = MvpRoomGrid.sizeOf(world);
                int margin = dungeon == null ? ARENA_SIDE_MARGIN : MvpDoorArt.VIEW_MARGIN;
                int displayWidth = room.width() + margin * 2;
                int headroom = dungeon == null ? ARENA_HEADROOM + (chatSender == null ? 0 : CHAT_HEADROOM) : MvpDoorArt.VIEW_MARGIN;
                int displayHeight = room.height() + headroom + (dungeon == null ? ARENA_FOOTROOM : MvpDoorArt.VIEW_MARGIN);
                double mapColumn = dungeon == null ? 0 : MvpMapArt.COMPACT_WIDTH * MAP_ZOOM + 16;
                double fullWidth = displayWidth * ROOM_ZOOM + mapColumn;
                double fit = Math.min((getWidth() - 4.0) / fullWidth, (getHeight() - 4.0) / (displayHeight * ROOM_ZOOM));
                if (fit <= 0) { return; }
                double left = (getWidth() - fullWidth * fit) / 2;
                double scale = fit * ROOM_ZOOM;
                double top = (getHeight() - displayHeight * scale) / 2;
                if (dungeon != null) {
                    Graphics2D map = (Graphics2D) g.create();
                    try {
                        map.translate(left, top);
                        map.scale(fit * MAP_ZOOM, fit * MAP_ZOOM);
                        renderer.paintCompactMap(map, dungeon, world.stageId(), now);
                    } finally { map.dispose(); }
                }
                g.translate(left + mapColumn * fit + margin * scale, top + headroom * scale);
                g.scale(scale, scale);
                renderer.connectionNotice(banner(now), connectionNotice != null);
                renderer.paint(g, world, self, now, dungeon);
                if (!expandedMap && world != null) { damage.paintNumbers(g, damageFont, world, now); }
                descent.paint(g, -margin, -headroom, displayWidth, displayHeight, descentFont, now);
            } finally { g.dispose(); }
        }
    }
}
