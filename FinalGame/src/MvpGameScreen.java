import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.KeyboardFocusManager;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.AffineTransform;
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
    private static final int CHAT_HISTORY_SIZE = 7;
    private static final int CHAT_VISIBLE_LINES = 4;
    private static final String CONTROL_HINT = "W A S D  이동     ↑ ↓ ← →  공격";
    private static final String SPECTATOR_HINT = "관전 중  ·  조작 없이 경기를 봅니다";
    private static final String MAP_HINT = "Tab  지도 크기 · M  표시 / 숨기기";
    private static final long SIGNAL_COOLDOWN = 600_000_000L;
    private static final long RECONNECTED_NOTICE_NANOS = 2_500_000_000L;
    private static final Color BACKGROUND = new Color(25, 22, 33);
    private static final Color LIGHT = new Color(234, 236, 219);
    private static final Color MUTED = new Color(220, 201, 183);
    private final JPanel root = new GamePanel();
    private final JPanel roomActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    private final java.util.Map<JComponent, Dimension> roomActionSizes = new java.util.IdentityHashMap<>();
    private final Arena canvas = new Arena();
    private final JLabel selfLabel = label("selfLabel", "내 플레이어 —");
    private final JLabel pingLabel = label("pingLabel", "");
    private final JLabel stageLabel = label("stageLabel", "STAGE —");
    private final JLabel matchGoldLabel = label("matchGoldLabel", "경기 골드 0");
    private final JLabel potionLabel = label("potionLabel", "포션 0");
    private final JLabel healthLabel = new ShellLabel("healthLabel");
    private final JLabel partnerLabel = label("partnerLabel", "동료 대기 중");
    private final JLabel partnerHealth = new ShellLabel("partnerHealth");
    private final PlayerHud localHud = new PlayerHud(true);
    private final PlayerHud partnerHud = new PlayerHud(false);
    private final GoldHud goldHud = new GoldHud();
    private final JLabel movementKeys = label("movementKeys", CONTROL_HINT);
    private final JLabel phaseLabel = label("phaseLabel", "게임 대기 중");
    private final JLabel lobbyLabel = label("lobbyLabel", "");
    private final JLabel inputLabel = label("inputLabel", "");
    private String roomCaption = "";
    private final JLabel controls = label("controls", "");
    private final JTextField chatInput = new JTextField();
    private final Footer footer = new Footer();
    private final MemberPanel memberPanel = new MemberPanel();
    private record ChatLine(String sender, String text, boolean mine, boolean whisper) {
        String full() { return sender.isEmpty() ? text : sender + ": " + text; }
    }
    private final ArrayDeque<ChatLine> chatHistory = new ArrayDeque<>(CHAT_HISTORY_SIZE);
    private final MvpGamePresentation presentation = new MvpGamePresentation();
    private final MvpStageDescent descent = new MvpStageDescent();
    private final MvpEndingScene ending;
    private Runnable resultSkipped = () -> { };
    private final java.util.function.Consumer<MvpSound> sound;
    private final MvpDamageFeedback damage = new MvpDamageFeedback(java.util.concurrent.ThreadLocalRandom.current()::nextBoolean);
    private boolean paintedVignette;
    private final java.util.ArrayDeque<String> discoveries = new java.util.ArrayDeque<>();
    private long noticeUntil;

    @Override public java.awt.image.BufferedImage discoveryArt(String id) {
        return switch (id) {
            case "cat" -> sprites.nyangIdle("down");
            case "chicken", "sangchi" -> sprites.monster(id, "down", 0);
            case "vscode" -> sprites.boss(false, 0) == null ? null : sprites.boss(false, 0).image();
            case "claude" -> sprites.claudeArt() == null ? null : sprites.claudeArt().portrait();
            default -> sprites.item(id);
        };
    }

    @Override public void discoveryNotice(String name) {
        if (discoveries.isEmpty()) { noticeUntil = clock.getAsLong() + 2_400_000_000L; }
        discoveries.add(name);
        root.repaint();
    }

    private void paintDiscovery(Graphics2D g, int width, long now) {
        while (!discoveries.isEmpty() && now >= noticeUntil) {
            discoveries.remove();
            noticeUntil += 2_400_000_000L;
        }
        if (discoveries.isEmpty()) { return; }
        String text = "도감   ·   " + discoveries.peek();
        g.setFont(sprites.font((float) (14 * uiScale())));
        var metrics = g.getFontMetrics();
        int w = metrics.stringWidth(text) + 36, x = (width - w) / 2, y = (int) (64 * uiScale());
        g.setColor(new java.awt.Color(38, 27, 24, 240));
        g.fillRect(x, y, w, metrics.getHeight() + 14);
        g.setColor(new java.awt.Color(255, 218, 132));
        g.drawRect(x + 2, y + 2, w - 5, metrics.getHeight() + 9);
        g.drawString(text, x + 18, y + 7 + metrics.getAscent());
    }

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
    enum MapMode { HIDDEN, COMPACT, EXPANDED }
    private enum ChatMode { PREVIEW, OPEN, COLLAPSED }
    private MapMode mapMode = MapMode.COMPACT;
    private boolean hitboxes;
    private ChatMode chatMode = ChatMode.PREVIEW;
    private int chatScroll;
    private final LinkedHashSet<Integer> mapKeysHeld = new LinkedHashSet<>();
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
        ending = new MvpEndingScene(sprites);
        damageFont = sprites.font(16);
        descentFont = sprites.font(25);
        renderer = new MvpArenaRenderer(sprites);
        root.setName("mvpGameScreen");
        root.setBackground(BACKGROUND);
        root.setPreferredSize(new Dimension(1040, 826));
        root.setMinimumSize(new Dimension(760, 560));
        root.setFocusable(true);
        root.setFocusTraversalKeysEnabled(false);
        selfLabel.setForeground(new Color(158, 204, 178));
        partnerLabel.setForeground(new Color(225, 181, 121));
        pingLabel.setForeground(MUTED);
        pingLabel.setToolTipText("서버 왕복 지연 시간");
        pingLabel.setVisible(false);
        roomActions.setOpaque(false);
        roomActions.add(pingLabel);
        localHud.setName("localPlayerHud");
        localHud.add(selfLabel); localHud.add(healthLabel);
        partnerHud.setName("partnerPlayerHud");
        partnerHud.add(partnerLabel); partnerHud.add(partnerHealth);
        goldHud.setName("matchGoldHud");
        goldHud.add(matchGoldLabel);
        root.add(localHud); root.add(partnerHud); root.add(goldHud);
        for (JLabel item : new JLabel[] {stageLabel, phaseLabel, lobbyLabel, potionLabel, controls, movementKeys, inputLabel}) {
            item.setForeground(MUTED);
            root.add(item);
        }
        potionLabel.setVisible(false);
        potionLabel.setToolTipText("Q · 회복 포션 사용 (체력 +" + MvpGameModule.SHOP_HEAL + ")");
        inputLabel.setVisible(false);
        inputLabel.setForeground(new Color(247, 188, 81));
        root.add(roomActions);
        canvas.setName("gameArena");
        canvas.setFocusable(true);
        canvas.setFocusTraversalKeysEnabled(false);
        footer.setName("gameChatPanel");
        footer.setOpaque(false);
        chatInput.setName("gameChatInput");
        chatInput.setOpaque(false);
        chatInput.setForeground(LIGHT);
        chatInput.setCaretColor(LIGHT);
        chatInput.setSelectionColor(new Color(74, 83, 77));
        chatInput.setBorder(BorderFactory.createEmptyBorder());
        chatInput.getAccessibleContext().setAccessibleName("게임 채팅");
        chatInput.setToolTipText("Enter로 전송 · Esc로 닫기");
        chatInput.setVisible(false);
        chatInput.addActionListener(event -> submitChat());
        chatInput.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "close-chat");
        chatInput.getActionMap().put("close-chat", new AbstractAction() {
            private static final long serialVersionUID = 1L;
            @Override public void actionPerformed(ActionEvent event) { closeChat(); }
        });
        footer.add(chatInput);
        footer.setVisible(false);
        root.add(memberPanel, 0);
        root.add(footer);
        root.add(canvas); // The arena is the back layer; HUD controls retain normal Swing focus and IME input.
        bindKeys();
        FocusAdapter focus = new FocusAdapter() {
            @Override public void focusLost(FocusEvent event) {
                clearInput(true);
                mapKeysHeld.clear();
                collapseMap();
            }
        };
        canvas.addFocusListener(focus); root.addFocusListener(focus);
        timer = new Timer(FRAME_DELAY_MS, ignored -> pulse());
        root.addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) == 0) { return; }
            if (root.isShowing() && self != null && animate) { timer.start(); }
            else {
                clearInput(true);
                mapKeysHeld.clear();
                collapseMap();
                timer.stop();
            }
        });
    }

    @Override public JComponent component() { return root; }

    @Override public boolean placeRoomAction(JComponent action) {
        roomActionSizes.putIfAbsent(action, new Dimension(action.getPreferredSize()));
        roomActions.add(action, 0);
        root.revalidate();
        return true;
    }

    @Override
    public void enterRoom(String selfPlayerId, GameInputSink sink) {
        requireEdt();
        ContractIds.player(selfPlayerId);
        Objects.requireNonNull(sink);
        leaveRoom();
        self = selfPlayerId;
        input = sink;
        selfLabel.setText("나");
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
        selfLabel.setText("관전 중");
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
        log(renderer.name(signal.playerId()) + " 신호 · " + signal.kind().label);
        if (!signal.playerId().equals(self)) { sound.accept(MvpSound.MENU); }
        root.repaint();
    }

    @Override
    public void showPresence(java.util.Map<String, Integer> awaySeconds) {
        requireEdt();
        if (self == null) { return; }
        for (var entry : awaySeconds.entrySet()) {
            if (!awayPlayers.containsKey(entry.getKey())) {
                log(renderer.name(entry.getKey()) + " 연결 끊김 · " + entry.getValue() + "초 안에 돌아오면 이어서 진행");
            }
        }
        for (String playerId : awayPlayers.keySet()) {
            if (awaySeconds.containsKey(playerId)) { continue; }
            boolean seated = lobby != null && lobby.members().stream().anyMatch(member -> member.playerId().equals(playerId));
            log(renderer.name(playerId) + (seated ? " 다시 연결됨" : " 재접속 시간 초과"));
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
            collapseMap();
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
        append(new ChatLine("", line, false, false));
    }

    private void append(ChatLine line) {
        if (chatHistory.size() == CHAT_HISTORY_SIZE) { chatHistory.removeFirst(); }
        chatHistory.addLast(line);
        chatScroll = 0;
        footer.repaint();
    }

    @Override
    public void showNames(java.util.Map<String, String> names) {
        requireEdt();
        if (!renderer.setNames(names)) { return; }
        memberPanel.dismiss();
        if (lobby != null) { showLobby(lobby); }
        else { updateLabels(); root.repaint(); }
    }

    @Override
    public void showLobby(LobbySnapshot next) {
        requireEdt();
        Objects.requireNonNull(next);
        if (self == null) { return; }
        if (roomId != null && !roomId.equals(next.roomId())) { clearGame(); }
        roomId = next.roomId();
        lobby = next;
        if (lobby.phase() == LobbySnapshot.Phase.WAITING) { clearInput(true); collapseMap(); }
        lobbyLabel.setText(lobby.phase() == LobbySnapshot.Phase.PLAYING ? "" : lobby.members().stream()
                .map(member -> renderer.name(member.playerId()) + (member.ready() ? " 준비" : " 대기")).collect(Collectors.joining("  /  ")));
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
            collapseMap();
            presentation.reset();
            if (bossDefeated) {
                renderer.resetForBossClear(now);
            } else if (roomChanged || renderer.bossDefeatMillisRemaining(now) == 0) { renderer.reset(); }
        } else if (bossDefeated) { renderer.resetForBossClear(now); }
        if (latest != null && latest.matchId().equals(next.matchId()) && latest.game().phase() == GameSnapshot.Phase.RUNNING
                && (next.game().phase() == GameSnapshot.Phase.TRANSITION || next.game().stageId() > latest.game().stageId())) {
            sound.accept(MvpSound.STAIRS);
        }
        MvpBossSounds.accept(roomChanged ? null : latest.game(), next.game(), sound);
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
        ending.accept(next, now, renderer.bossDefeatMillisRemaining(now));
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
                else if (!previous.items().equals(player.items()) && player.items().size() > previous.items().size()) { sound.accept(MvpSound.COIN); }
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
        return Math.max(ending.remaining(now), Math.max(renderer.bossDefeatMillisRemaining(now), damage.vignetteMillis(now)));
    }

    @Override public void onResultSkipped(Runnable refresh) { resultSkipped = Objects.requireNonNull(refresh); }

    @Override
    public void enableChat(Predicate<String> send) {
        requireEdt();
        chatSender = Objects.requireNonNull(send);
        footer.setVisible(true);
        footer.setToolTipText("");
        updateControls();
        root.revalidate();
        root.repaint();
    }

    @Override public void showWhisper(String caption, String text) {
        requireEdt();
        // 개인 메시지는 채팅 기록에만 남긴다. 캐릭터 말풍선에는 전달하지 않는다.
        append(new ChatLine(caption, text, false, true));
    }

    @Override public void showMembers(java.util.List<Member> members) {
        requireEdt();
        memberPanel.rows = java.util.List.copyOf(members);
        memberPanel.getAccessibleContext().setAccessibleDescription(members.toString());
        memberPanel.setVisible(true);
        root.revalidate();
        root.repaint();
    }

    @Override
    public void showChat(String playerId, String text) {
        showChat(playerId, renderer.name(playerId), text);
    }

    @Override public void showChat(String playerId, String caption, String text) {
        requireEdt();
        if (chatSender == null) { return; }
        append(new ChatLine(caption, text, playerId.equals(self), false));
        renderer.showChat(playerId, text, clock.getAsLong());
        root.repaint();
    }

    @Override public java.util.concurrent.CompletableFuture<Void> prepareOutfit(PlayerOutfit outfit) {
        return sprites.prepare(outfit);
    }

    @Override public void paintOutfitPreview(Graphics2D g, PlayerOutfit outfit, boolean rear, int x, int feet, double scale) {
        renderer.paintOutfitPreview(g, outfit, rear, x, feet, scale);
    }

    @Override public void showHitboxes(boolean enabled) {
        requireEdt();
        hitboxes = enabled;
        canvas.repaint();
    }

    @Override public void showOutfits(java.util.Map<String, PlayerOutfit> players) {
        requireEdt();
        renderer.setOutfits(players);
        root.repaint();
    }

    @Override public void showMatchGold(long gold) {
        requireEdt();
        matchGold = gold;
        matchGoldLabel.setText(Long.toString(gold));
        matchGoldLabel.setToolTipText("경기 골드 " + gold);
        root.repaint();
    }

    @Override public void showPing(long millis) {
        requireEdt();
        pingLabel.setText(millis < 0 ? "(-- ms)" : "(" + millis + " ms)");
        pingLabel.setVisible(true);
        root.revalidate();
    }

    private void submitChat() {
        String text = chatInput.getText().strip();
        if (text.isEmpty() || chatSender != null && chatSender.test(text)) {
            chatInput.setText("");
            closeChat();
        } else {
            chatInput.setToolTipText("전송하지 못했습니다. Enter로 다시 전송");
        }
    }

    private void openChat() {
        if (chatSender == null) { return; }
        clearInput(true); collapseMap();
        chatScroll = 0;
        setChatMode(ChatMode.OPEN);
    }

    private boolean chatOpen() { return chatMode == ChatMode.OPEN; }

    private void closeChat() { setChatMode(ChatMode.PREVIEW); }

    private void setChatMode(ChatMode mode) {
        chatMode = mode;
        chatInput.setVisible(chatOpen());
        root.revalidate(); root.doLayout(); footer.doLayout(); root.repaint();
        (chatOpen() ? chatInput : root).requestFocusInWindow();
    }

    private boolean inShop() { return dungeon != null && dungeon.currentRoom().kind() == DungeonLayout.Kind.SHOP; }

    private GameSnapshot.Player localPlayer() {
        return latest == null ? null : latest.game().players().stream().filter(p -> p.playerId().equals(self)).findFirst().orElse(null);
    }

    private void updateControls() {
        String hints = dungeon == null ? "" : MAP_HINT;
        if (spectating) {
            controls.setText(hints);
            return;
        }
        if (dungeon != null) {
            boolean exitOpen = latest != null && dungeon.stageExitOpen(latest.game().phase());
            hints += exitOpen ? "    문으로 돌아가기 · 계단 근처에서 E" : "    열린 문으로 이동";
        }
        var player = localPlayer();
        boolean inventory = player != null && player.potions() >= 0;
        if (inventory) { hints += "    Q  포션 사용"; }
        if (latest != null && latest.rulesVersion().equals(MvpGameModule.ITEM_PLAN.rulesVersion())) {
            if (inShop()) { hints += "    E  가까운 상품 구매"; }
            else if (dungeon != null && dungeon.currentRoom().kind() == DungeonLayout.Kind.GOLD) { hints += "    E  내 보상 1개 선택"; }
        } else if (inShop()) {
            hints += inventory ? "    E  포션 구매" : "    E  체력 +" + MvpGameModule.SHOP_HEAL + " (" + MvpGameModule.HEAL_PRICE + " G)";
        }
        if (latest != null && latest.game().itemOffers().stream().anyMatch(GameSnapshot.ItemOffer::drop)) { hints += "    E  아이템 줍기"; }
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
        renderer.setNames(java.util.Map.of());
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
        chatMode = ChatMode.PREVIEW; chatScroll = 0;
        memberPanel.dismiss();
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
        mapKeysHeld.clear();
        mapMode = MapMode.COMPACT;
        discoveries.clear();
        latest = null; dungeon = null; presentation.reset(); renderer.reset(); damage.reset(); descent.reset();
        ending.reset();
    }

    private void bindKeys() {
        for (int key : new int[] {KeyEvent.VK_TAB, KeyEvent.VK_M}) {
            for (boolean release : new boolean[] {false, true}) {
                KeyStroke stroke = KeyStroke.getKeyStroke(key, 0, release);
                String action = "map-" + key + (release ? "-release" : "-press");
                root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(stroke, action);
                root.getInputMap(JComponent.WHEN_FOCUSED).put(stroke, action);
                root.getActionMap().put(action, new AbstractAction() {
                    private static final long serialVersionUID = 1L;
                    @Override public void actionPerformed(ActionEvent event) { mapKeyChanged(key, release); }
                });
            }
        }
        KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
        root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(escape, "close-chat-or-skip-ending");
        root.getInputMap(JComponent.WHEN_FOCUSED).put(escape, "close-chat-or-skip-ending");
        root.getActionMap().put("close-chat-or-skip-ending", new AbstractAction() {
            private static final long serialVersionUID = 1L;
            @Override public void actionPerformed(ActionEvent event) {
                if (chatOpen()) { closeChat(); }
                else if (memberPanel.isVisible()) { memberPanel.dismiss(); }
                else if (ending.skip(clock.getAsLong())) { resultSkipped.run(); }
            }
        });
        KeyStroke enter = KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0);
        root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(enter, "open-chat");
        root.getInputMap(JComponent.WHEN_FOCUSED).put(enter, "open-chat");
        root.getActionMap().put("open-chat", new AbstractAction() {
            private static final long serialVersionUID = 1L;
            @Override public void actionPerformed(ActionEvent event) {
                openChat();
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

    private void mapKeyChanged(int key, boolean release) {
        if (release) { mapKeysHeld.remove(key); return; }
        if (!mapKeysHeld.add(key) || chatOpen() || textEntryFocused() || connectionNotice != null) { return; }
        if (dungeon == null || latest == null || latest.game().phase() != GameSnapshot.Phase.RUNNING) { return; }
        if (key == KeyEvent.VK_M) {
            mapMode = mapMode == MapMode.HIDDEN ? MapMode.COMPACT : MapMode.HIDDEN;
        } else {
            if (mapMode == MapMode.HIDDEN) { return; }
            if (mapMode == MapMode.COMPACT) { clearInput(true); }
            mapMode = mapMode == MapMode.COMPACT ? MapMode.EXPANDED : MapMode.COMPACT;
        }
        root.repaint();
    }

    private void collapseMap() {
        if (mapMode == MapMode.EXPANDED) {
            mapMode = MapMode.COMPACT;
            root.repaint();
        }
    }

    boolean mapExpanded() { return mapMode == MapMode.EXPANDED; }
    MapMode mapMode() { return mapMode; }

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
        if (chatOpen() || textEntryFocused() || mapExpanded() || signalSender == null || spectating
                || connectionNotice != null || latest == null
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
            if (dungeon != null && dungeon.stageExitOpen(latest.game().phase())
                    && MvpStageExit.inRange(MvpRoomGrid.sizeOf(latest.game()), player.x(), player.y())) {
                send(new GameInput.Interact());
                return;
            }
            if (latest.rulesVersion().equals(MvpGameModule.ITEM_PLAN.rulesVersion()) || !latest.game().itemOffers().isEmpty()) {
                hint = interactionHint(player);
                if (hint == null) { send(new GameInput.Interact()); return; }
            } else {
                if (!inShop()) { return; }
                if (player.potions() < 0) { send(new GameInput.BuyHeal()); return; }
                if (Math.max(matchGold, player.gold()) >= MvpGameModule.HEAL_PRICE) { send(new GameInput.BuyPotion()); return; }
                hint = "골드 부족 · " + MvpGameModule.HEAL_PRICE + " G 필요";
            }
        } else {
            if (player.potions() < 0) { return; }
            if (player.potions() == 0) { hint = "포션이 없습니다"; }
            else if (player.hp() == player.maxHp()) { hint = "체력이 가득 찼습니다"; }
            else { send(new GameInput.UsePotion()); return; }
        }
        hint(hint, now);
    }

    private String interactionHint(GameSnapshot.Player player) {
        var offers = latest.game().itemOffers().stream().filter(offer -> offer.availableTo(self)).toList();
        var nearest = offers.stream().min(java.util.Comparator.comparingDouble(offer ->
                Math.hypot(offer.x() - player.x() - 14, offer.y() - player.y() - 14)));
        if (nearest.isPresent() && Math.hypot(nearest.get().x() - player.x() - 14, nearest.get().y() - player.y() - 14) <= 72) {
            var offer = nearest.get();
            if (player.items().contains(offer.itemId())) { return "이미 획득한 아이템입니다"; }
            if (player.gold() < offer.price()) { return "골드 부족 · " + offer.price() + " G 필요"; }
            if (!offer.drop() && offer.itemId().equals("stale-lunch") && player.hp() == player.maxHp()) { return "체력이 가득 찼습니다"; }
            return null;
        }
        if (inShop() && Math.hypot(MvpRoomGrid.sizeOf(latest.game()).centerX() - player.x() - 14,
                MvpRoomGrid.sizeOf(latest.game()).centerY() - player.y() - 14) <= 72) {
            return player.gold() >= MvpGameModule.HEAL_PRICE ? null : "골드 부족 · " + MvpGameModule.HEAL_PRICE + " G 필요";
        }
        if (dungeon != null && dungeon.currentRoom().kind() == DungeonLayout.Kind.GOLD && offers.isEmpty()) {
            return "이 방의 보상은 이미 선택했습니다";
        }
        return "아이템에 가까이 가세요";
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
            // 아이템 모드는 서버의 50ms 판정에 맞춰 갱신한다. 실제 발사 간격은 서버의 공속 수치가 정한다.
            long attackRefresh = hasRunInventory()
                    ? MvpGameRules.TICK_NANOS : ATTACK_INTERVAL;
            if (attack != null && now - lastAttack >= attackRefresh) {
                send(attack);
                lastAttack = now;
            }
        }
        boolean vignette = damage.vignetteMillis(clock.getAsLong()) > 0;
        if (vignette || paintedVignette || !discoveries.isEmpty()) { root.repaint(); } else { canvas.repaint(); }
        if (chatSender != null) { footer.repaint(); }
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
        return !mapExpanded() && !chatOpen() && !spectating && connectionNotice == null
                && input != null && latest != null && lobby != null && lobby.phase() == LobbySnapshot.Phase.PLAYING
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
        roomCaption = room == null ? "" : room.label()
                + (room.cleared() ? (room.kind().combat() ? " · 정리 완료" : " · 문 열림") : " · 문 잠김");
        canvas.getAccessibleContext().setAccessibleDescription(roomCaption);
        var player = spectating && game != null ? game.players().stream().findFirst().orElse(null) : localPlayer();
        if (spectating) { selfLabel.setText(player == null ? "관전 중" : renderer.name(player.playerId())); }
        else if (self != null) { selfLabel.setText(renderer.name(self) + " 나"); }
        healthLabel.setText(player == null ? "체력 —" : "체력 " + player.hp() + " / " + player.maxHp());
        healthLabel.setIcon(player == null ? null : sprites.hudArt().shells(player.hp(), player.maxHp()));
        healthLabel.setToolTipText(healthLabel.getText());
        String firstHudPlayer = player == null ? self : player.playerId();
        var partner = game == null ? null
                : game.players().stream().filter(p -> !p.playerId().equals(firstHudPlayer)).findFirst().orElse(null);
        partnerLabel.setText(partner == null ? "동료 대기 중" : renderer.name(partner.playerId()) + (spectating ? "" : " 동료"));
        partnerHealth.setIcon(partner == null ? null : sprites.hudArt().shells(partner.hp(), partner.maxHp()));
        partnerHealth.setText(partner == null ? "동료 대기 중" : "체력 " + partner.hp() + " / " + partner.maxHp());
        partnerHealth.setToolTipText(partnerHealth.getText());
        potionLabel.setVisible(!spectating && player != null && player.potions() >= 0);
        if (potionLabel.isVisible()) { potionLabel.setText("포션 " + player.potions()); }
        phaseLabel.setText(game == null ? "게임 대기 중" : switch (game.phase()) {
            case RUNNING -> "플레이 중";
            case TRANSITION -> "다음 스테이지 준비 중";
            case CLEARED -> "클리어";
            case FAILED -> "전원 쓰러짐";
            case ABORTED -> "경기 취소";
        });
        phaseLabel.setVisible(game == null || game.phase() != GameSnapshot.Phase.RUNNING);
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

    private double uiScale() { return Math.min(root.getWidth() / 960.0, root.getHeight() / 540.0); }

    private void place(JComponent c, double x, double y, double width, double height) {
        double scale = uiScale();
        c.setBounds((int) Math.round(x * scale), (int) Math.round(y * scale),
                (int) Math.round(width * scale), (int) Math.round(height * scale));
    }

    private Graphics2D pixels(Graphics graphics, double scale) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.scale(scale, scale);
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
        return g;
    }

    /** The label's text remains available to screen readers; its visible value is the shell strip. */
    private final class ShellLabel extends JLabel {
        private static final long serialVersionUID = 1L;
        ShellLabel(String name) { super("체력 —"); setName(name); }
        @Override protected void paintComponent(Graphics graphics) {
            if (getIcon() == null) { return; }
            Graphics2D g = pixels(graphics, uiScale());
            try { getIcon().paintIcon(this, g, 0, 0); } finally { g.dispose(); }
        }
    }

    private final class PlayerHud extends JPanel {
        private static final long serialVersionUID = 1L;
        private final boolean local;
        PlayerHud(boolean local) { super(null); this.local = local; setOpaque(false); }
        @Override public void doLayout() {
            place(local ? selfLabel : partnerLabel, 47, 5, 117, 16);
            place(local ? healthLabel : partnerHealth, 49, 21, 104, 18);
        }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = pixels(graphics, uiScale());
            try { sprites.hudArt().player(g, local); } finally { g.dispose(); }
        }
    }

    private final class GoldHud extends JPanel {
        private static final long serialVersionUID = 1L;
        GoldHud() { super(null); setOpaque(false); }
        @Override public void doLayout() { place(matchGoldLabel, 28, 3, 32, 18); }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = pixels(graphics, uiScale());
            try { sprites.hudArt().gold(g); } finally { g.dispose(); }
        }
    }

    /** 명단은 채팅 네 줄과 독립적으로 열고, 선택한 계정의 고유 태그로 귓속말을 시작한다. */
    private final class MemberPanel extends JPanel {
        private static final long serialVersionUID = 1L;
        private transient java.util.List<Member> rows = java.util.List.of();

        MemberPanel() {
            setName("roomMembers");
            setVisible(false);
            setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseClicked(MouseEvent event) {
                    double y = event.getY() / uiScale();
                    int index = (int) ((y - 57) / 23);
                    if (y < 57 || index >= rows.size()) { dismiss(); return; }
                    Member selected = rows.get(index);
                    if (selected.seat().equals(self)) { return; }
                    dismiss();
                    openChat();
                    chatInput.setText("/w " + selected.tag() + " ");
                }
            });
        }

        void dismiss() {
            rows = java.util.List.of();
            getAccessibleContext().setAccessibleDescription(null);
            setVisible(false);
        }

        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = pixels(graphics, uiScale());
            try {
                int height = 94 + 23 * rows.size();
                g.setColor(new Color(26, 23, 33)); g.fillRect(0, 0, 414, height);
                g.setColor(new Color(179, 142, 100)); g.drawRect(2, 2, 409, height - 5);
                g.setFont(sprites.font(14)); g.drawString("방 명단  " + rows.size() + "명", 15, 24);
                g.setFont(sprites.font(11)); g.drawString("Esc  닫기", 341, 23);
                g.setColor(MUTED);
                g.drawString("자리", 16, 47); g.drawString("닉네임", 86, 47);
                g.drawString("고유 태그", 236, 47); g.drawString("스테이지 클리어", 313, 47);
                for (int i = 0; i < rows.size(); i++) {
                    Member row = rows.get(i);
                    int y = 57 + 23 * i;
                    g.setColor(new Color(46, 39, 47)); g.fillRect(10, y, 394, 21);
                    g.setColor(row.seat().equals(self) ? new Color(158, 204, 178) : LIGHT);
                    g.drawString(row.seat() + (row.seat().startsWith("S") ? " 관전" : " 참가"), 16, y + 15);
                    g.drawString(MvpArenaRenderer.fitChatLine(g.getFontMetrics(), row.nickname(), 145), 86, y + 15);
                    g.drawString(row.tag(), 236, y + 15);
                    g.drawString(row.clears() + "회", 341, y + 15);
                }
                g.setColor(MUTED); g.drawString("상대를 클릭하면 귓속말을 보낼 수 있어요", 15, height - 14);
            } finally { g.dispose(); }
        }
    }

    private final class Footer extends JPanel {
        private static final long serialVersionUID = 1L;
        private final SpriteButton toggle = new SpriteButton("toggle", "Enter  팀 대화", MvpGameScreen.this::openChat);
        private final SpriteButton collapse = new SpriteButton("collapse", "", () -> setChatMode(ChatMode.COLLAPSED));
        private final SpriteButton send = new SpriteButton("send", "", MvpGameScreen.this::submitChat);

        Footer() {
            super(null);
            collapse.getAccessibleContext().setAccessibleName("채팅 접기");
            send.getAccessibleContext().setAccessibleName("채팅 전송");
            toggle.getAccessibleContext().setAccessibleName("팀 대화 펼치기");
            add(toggle); add(collapse); add(send);
            addMouseWheelListener(event -> {
                if (!chatOpen()) { return; }
                chatScroll = Math.clamp(chatScroll + event.getWheelRotation(), 0, Math.max(0, chatHistory.size() - CHAT_VISIBLE_LINES));
                repaint();
            });
        }

        @Override public void doLayout() {
            boolean open = chatOpen();
            boolean collapsed = chatMode == ChatMode.COLLAPSED;
            String channel = spectating ? "관전 대화" : "팀 대화";
            toggle.setText((collapsed ? "+ " : "Enter  ") + channel);
            toggle.getAccessibleContext().setAccessibleName(channel + " 펼치기");
            toggle.setVisible(!open); collapse.setVisible(!collapsed); send.setVisible(open);
            place(toggle, 0, 0, 98, 20);
            place(collapse, open ? 297 : 272, open ? 8 : 2, 16, 16);
            place(send, 287, 115, 16, 16);
            place(chatInput, 45, 115, 237, 16);
            chatInput.setFont(sprites.font((float) (11 * uiScale())));
        }

        @Override protected void paintComponent(Graphics graphics) {
            if (chatMode == ChatMode.COLLAPSED) { return; }
            boolean open = chatOpen();
            Graphics2D g = pixels(graphics, uiScale());
            try {
                MvpChatArt art = sprites.chatArt();
                if (open) { art.paint(g, "panel-open", 0, 0); }
                else { art.paintPassive(g, 22, 94); }
                g.setFont(sprites.font(11));
                if (open) {
                    art.paint(g, "header-label", 13, 5);
                    art.paint(g, "chat-drawing-" + MvpChatArt.frame(clock.getAsLong()), 18, 6);
                    g.setColor(new Color(61, 46, 46)); g.drawString(spectating ? "관전 대화" : "팀 대화", 38, 19);
                    g.setColor(MUTED); g.drawString("Enter 전송   Esc 닫기   /list 명단   /w #태그 내용", 14, 150);
                    art.paint(g, "input-focused", 13, 111);
                    art.paint(g, "chat-drawing-" + MvpChatArt.frame(clock.getAsLong()), 20, 115);
                    if (chatHistory.size() > CHAT_VISIBLE_LINES) {
                        art.paint(g, "scroll-track", 309, 34);
                        int range = chatHistory.size() - CHAT_VISIBLE_LINES;
                        int scrollY = 34 + (int) (50.0 * (range - chatScroll) / range);
                        art.paint(g, "scroll-thumb", 309, scrollY);
                    }
                }
                ChatLine[] lines = chatHistory.toArray(ChatLine[]::new);
                int end = lines.length - (open ? chatScroll : 0);
                int start = Math.max(0, end - CHAT_VISIBLE_LINES);
                int y = open ? 45 : 42;
                if (end == 0) { g.setColor(MUTED); g.drawString(spectating ? "관전자끼리 대화해 보세요" : "동료와 대화해 보세요", 14, y); }
                for (int i = start; i < end; i++, y += open ? 18 : 20) {
                    ChatLine line = lines[i];
                    String sender = line.sender().isEmpty() ? "알림" : line.sender();
                    String message = line.text();
                    g.setColor(line.whisper() ? new Color(216, 169, 255)
                            : line.mine() ? new Color(158, 204, 178) : new Color(225, 181, 121));
                    String caption = MvpArenaRenderer.fitChatLine(g.getFontMetrics(), sender, 120);
                    g.drawString(caption, 14, y);
                    int left = 21 + g.getFontMetrics().stringWidth(caption);
                    g.setColor(LIGHT);
                    g.drawString(MvpArenaRenderer.fitChatLine(g.getFontMetrics(), message, (open ? 302 : 279) - left), left, y);
                }
            } finally { g.dispose(); }
        }

        @Override public String getToolTipText(MouseEvent event) {
            if (chatMode == ChatMode.COLLAPSED || chatHistory.isEmpty()) { return null; }
            int end = chatHistory.size() - (chatOpen() ? chatScroll : 0);
            return chatHistory.stream().skip(Math.max(0, end - CHAT_VISIBLE_LINES)).limit(Math.min(end, CHAT_VISIBLE_LINES))
                    .map(ChatLine::full)
                    .map(line -> line.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"))
                    .collect(Collectors.joining("<br>", "<html>", "</html>"));
        }
    }

    private final class SpriteButton extends javax.swing.JButton {
        private static final long serialVersionUID = 1L;
        private final String id;
        SpriteButton(String id, String text, Runnable action) {
            super(text); this.id = id; setName("gameChat-" + id);
            setRolloverEnabled(true); setFocusable(false); setOpaque(false); setBorderPainted(false); setContentAreaFilled(false);
            addActionListener(event -> action.run());
        }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = pixels(graphics, uiScale());
            try {
                String state = !isEnabled() ? "disabled" : getModel().isPressed() ? "pressed" : getModel().isRollover() ? "hover" : "idle";
                sprites.chatArt().paint(g, id + "-" + state, 0, 0);
                if (!getText().isEmpty()) {
                    g.setFont(sprites.font(11)); g.setColor(LIGHT); g.drawString(getText(), 8, 14);
                }
            } finally { g.dispose(); }
        }
    }

    private final class GamePanel extends JPanel {
        private static final long serialVersionUID = 1L;
        private GamePanel() { super(null); }
        // HUD siblings overlap the arena, so partial arena/caret repaints must composite them again.
        @Override public boolean isOptimizedDrawingEnabled() { return false; }
        // Child repaints must go through the panel's transition and damage overlays.
        @Override protected boolean isPaintingOrigin() { return true; }
        @Override public void doLayout() {
            if (getWidth() <= 0 || getHeight() <= 0) { return; }
            double scale = uiScale(), width = getWidth() / scale, height = getHeight() / scale;
            canvas.setBounds(0, 0, getWidth(), getHeight());
            place(memberPanel, (width - 414) / 2, 45, 414, 94 + 23 * memberPanel.rows.size());
            for (JLabel item : new JLabel[] {selfLabel, partnerLabel, matchGoldLabel, stageLabel,
                    phaseLabel, lobbyLabel, controls, movementKeys, potionLabel, inputLabel, pingLabel}) {
                item.setFont(sprites.font((float) ((item == movementKeys || item == controls ? 9 : 11) * scale)));
            }
            place(localHud, 29, 23, 170, 43); place(partnerHud, 29, 70, 170, 43);
            place(goldHud, 29, 119, 64, 25);
            place(stageLabel, 102, 123, 98, 16);
            place(phaseLabel, 29, 150, 190, 16);
            place(lobbyLabel, 29, 167, 240, 16);
            place(potionLabel, 29, 184, 150, 16);
            place(inputLabel, width / 2 - 180, height - 84, 360, 16);
            place(movementKeys, 29, height - 28, 290, 14);
            place(controls, 29, height - 15, width - 220, 12);
            int chatHeight = switch (chatMode) {
                case PREVIEW -> 116;
                case OPEN -> 156;
                case COLLAPSED -> 20;
            };
            int chatWidth = switch (chatMode) {
                case PREVIEW -> 296;
                case OPEN -> 326;
                case COLLAPSED -> 98;
            };
            place(footer, 29, height - 82 - chatHeight, chatWidth, chatHeight);
            for (java.awt.Component action : roomActions.getComponents()) {
                action.setFont(sprites.font((float) (11 * scale)));
                Dimension base = roomActionSizes.get(action);
                if (base != null) {
                    action.setPreferredSize(new Dimension((int) Math.round(base.width * scale), (int) Math.round(base.height * scale)));
                }
            }
            Dimension actions = roomActions.getPreferredSize();
            roomActions.setBounds(getWidth() - actions.width - (int) (29 * scale),
                    getHeight() - actions.height - (int) (19 * scale), actions.width, actions.height);
        }
        @Override protected void paintChildren(Graphics g) {
            Graphics2D pixel = (Graphics2D) g.create();
            try {
                pixel.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
                super.paintChildren(pixel);
                long now = clock.getAsLong();
                damage.paintCorners(pixel, getWidth(), getHeight(), now);
                paintDiscovery(pixel, getWidth(), now);
                if (descent.active(now) && latest != null) {
                    var view = arenaView(MvpRoomGrid.sizeOf(latest.game()), getWidth(), getHeight());
                    if (view.scale() > 0) {
                        Font font = descentFont.deriveFont((float) (descentFont.getSize2D() * uiScale()));
                        descent.paint(pixel, getWidth(), getHeight(), view.roomToScreen(), font, now);
                    }
                }
            } finally { pixel.dispose(); }
        }
    }

    private record ArenaView(int margin, int headroom, int width, int height, double scale, AffineTransform roomToScreen) { }

    private ArenaView arenaView(MvpRoomGrid.Size room, int width, int height) {
        int margin = dungeon == null ? ARENA_SIDE_MARGIN : MvpDoorArt.VIEW_MARGIN;
        int headroom = dungeon == null ? ARENA_HEADROOM + (chatSender == null ? 0 : CHAT_HEADROOM) : MvpDoorArt.VIEW_MARGIN;
        int displayWidth = room.width() + margin * 2;
        int displayHeight = room.height() + headroom + (dungeon == null ? ARENA_FOOTROOM : MvpDoorArt.VIEW_MARGIN);
        double scale = Math.min((width - 8.0) / displayWidth, (height - 8.0) / displayHeight);
        double x = (width - displayWidth * scale) / 2 + margin * scale;
        double y = (height - displayHeight * scale) / 2 + headroom * scale;
        return new ArenaView(margin, headroom, displayWidth, displayHeight, scale, new AffineTransform(scale, 0, 0, scale, x, y));
    }

    private void paintScreenHud(Graphics graphics, GameSnapshot world, long now) {
        double scale = uiScale();
        if (scale <= 0) { return; }
        Graphics2D g = pixels(graphics, scale);
        try {
            int width = (int) (root.getWidth() / scale), height = (int) (root.getHeight() / scale);
            if (world != null) {
                world.monsters().stream().filter(m -> m.kindId().equals(MvpVscodeBossAttack.KIND_ID)
                        || m.kindId().equals(MvpClaudeBossAttack.KIND_ID)).findFirst().ifPresent(boss -> {
                    sprites.hudArt().boss(g, boss, width / 2, height - 30);
                    g.setFont(sprites.font(11)); g.setColor(LIGHT);
                    String name = boss.kindId().equals(MvpClaudeBossAttack.KIND_ID) ? "클로드" : "응답 없는 에디터";
                    g.drawString(name, (width - g.getFontMetrics().stringWidth(name)) / 2, height - 57);
                });
            }
            paintInventory(g, world, scale, width, height);
            if (world != null && dungeon != null && sprites.mapArt() != null) { paintMap(g, world, now, width, height); }
            paintConnectionNotice(g, now, width);
        } finally { g.dispose(); }
    }

    private boolean hasRunInventory() {
        if (latest == null) { return false; }
        var player = localPlayer();
        return latest.rulesVersion().equals(MvpGameModule.ITEM_PLAN.rulesVersion())
                || player != null && !player.items().isEmpty();
    }

    private void paintInventory(Graphics2D graphics, GameSnapshot world, double scale, int width, int height) {
        canvas.inventoryScale = 0;
        if (world == null || dungeon == null || mapExpanded() || latest == null
                || !hasRunInventory()) { return; }
        var player = localPlayer();
        if (player == null) { return; }
        int left = width - 169, top = 181;
        double fit = Math.min(1, Math.max(0, height - top - 82.0) / MvpItemArt.inventoryHeight(player));
        if (fit <= 0) { return; }
        canvas.inventoryLeft = left * scale;
        canvas.inventoryTop = top * scale;
        canvas.inventoryScale = fit * scale;
        Graphics2D inventory = (Graphics2D) graphics.create();
        try {
            inventory.translate(left, top);
            inventory.scale(fit, fit);
            MvpItemArt.inventory(inventory, sprites, player);
        } finally { inventory.dispose(); }
    }

    private void paintMap(Graphics2D g, GameSnapshot world, long now, int width, int height) {
        if (mapMode == MapMode.COMPACT) {
            sprites.mapArt().paint(g, dungeon, world.stageId(), now, width - 169, 23, false);
            g.setFont(sprites.font(9)); g.setColor(MUTED); g.drawString("Tab  확대 · M  숨기기", width - 153, 164);
        } else if (mapMode == MapMode.EXPANDED) {
            g.setColor(new Color(16, 13, 23, 205)); g.fillRect(0, 0, width, height);
            sprites.mapArt().paint(g, dungeon, world.stageId(), now,
                    (width - MvpMapArt.EXPANDED_WIDTH) / 2, (height - MvpMapArt.EXPANDED_HEIGHT) / 2, true);
        } else {
            g.setFont(sprites.font(9)); g.setColor(MUTED); g.drawString("M  지도 보기", width - 150, 37);
        }
    }

    private void paintConnectionNotice(Graphics2D g, long now, int width) {
        String notice = banner(now);
        if (notice == null) { return; }
        g.setFont(sprites.font(13));
        var metrics = g.getFontMetrics();
        int padding = 16, sideHudWidth = 200;
        notice = MvpArenaRenderer.fitChatLine(metrics, notice, width - 2 * (sideHudWidth + padding));
        int textWidth = metrics.stringWidth(notice);
        int left = (width - textWidth) / 2;
        boolean warning = connectionNotice != null;
        g.setColor(warning ? new Color(92, 38, 42, 235) : new Color(26, 74, 66, 235));
        g.fillRoundRect(left - padding, 23, textWidth + 2 * padding, 28, 8, 8);
        g.setColor(warning ? new Color(255, 196, 170) : new Color(200, 255, 236));
        g.drawString(notice, left, 42);
    }

    private final class Arena extends JPanel {
        private static final long serialVersionUID = 1L;
        private double inventoryLeft, inventoryTop, inventoryScale;

        private Arena() { setToolTipText(""); }

        @Override public String getToolTipText(MouseEvent event) {
            var player = localPlayer();
            if (player == null || inventoryScale <= 0 || latest == null
                    || !hasRunInventory()) { return null; }
            var item = MvpItemArt.inventoryItemAt(player, (event.getX() - inventoryLeft) / inventoryScale,
                    (event.getY() - inventoryTop) / inventoryScale);
            if (item == null) { return null; }
            return "<html>" + item.name + "<br>" + item.description + "</html>";
        }

        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setColor(BACKGROUND); g.fillRect(0, 0, getWidth(), getHeight());
                long now = clock.getAsLong();
                GameSnapshot world = presentation.frame(now);
                MvpRoomGrid.Size room = MvpRoomGrid.sizeOf(world);
                var view = arenaView(room, getWidth(), getHeight());
                if (view.scale() <= 0) { return; }
                g.transform(view.roomToScreen());
                renderer.paint(g, world, self, now, dungeon);
                if (world != null && world.phase() == GameSnapshot.Phase.RUNNING && !mapExpanded() && !roomCaption.isEmpty()) {
                    g.setFont(sprites.font(12));
                    var metrics = g.getFontMetrics();
                    int width = metrics.stringWidth(roomCaption);
                    int x = room.centerX() - width / 2, baseline = room.height() - 9;
                    g.setColor(new Color(24, 21, 30, 205));
                    g.fillRect(x - 5, baseline - metrics.getAscent(), width + 10, metrics.getHeight());
                    g.setColor(LIGHT);
                    g.drawString(roomCaption, x, baseline);
                }
                if (!mapExpanded() && world != null) {
                    if (hitboxes && world.phase() == GameSnapshot.Phase.RUNNING) { MvpArenaRenderer.paintHitboxes(g, world); }
                    damage.paintNumbers(g, damageFont, world, now);
                }
                ending.paint(g, -view.margin(), -view.headroom(), view.width(), view.height(), now, world, renderer);
                paintScreenHud(graphics, world, now);
            } finally { g.dispose(); }
        }
    }
}
