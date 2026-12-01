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
    private static final int CHAT_HISTORY_SIZE = 7;
    private static final int CHAT_VISIBLE_LINES = 2;
    private static final String CONTROL_HINT = "W A S D  이동     ↑ ↓ ← →  공격";
    private static final Color BACKGROUND = new Color(25, 42, 46);
    private static final Color LIGHT = new Color(234, 236, 219);
    private final JPanel root = new JPanel(new BorderLayout(0, 12));
    private final Arena canvas = new Arena();
    private final JLabel selfLabel = label("selfLabel", "내 플레이어 —");
    private final JLabel stageLabel = label("stageLabel", "STAGE —");
    private final JLabel matchGoldLabel = label("matchGoldLabel", "경기 골드 0");
    private final JLabel healthLabel = label("healthLabel", "체력 —");
    private final JLabel phaseLabel = label("phaseLabel", "게임 대기 중");
    private final JLabel lobbyLabel = label("lobbyLabel", "");
    private final JLabel inputLabel = label("inputLabel", "");
    private final JLabel dungeonLabel = label("dungeonLabel", "");
    private final JLabel controls = label("controls", CONTROL_HINT);
    private final JTextField chatInput = new JTextField();
    private final Footer footer = new Footer();
    private final ArrayDeque<String> chatHistory = new ArrayDeque<>(CHAT_HISTORY_SIZE);
    private final MvpGamePresentation presentation = new MvpGamePresentation();
    private final MvpSprites sprites;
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

    public MvpGameScreen() { this(System::nanoTime, true); }

    /** 검사는 시간을 직접 진행하며 Swing 타이머 없이 동일한 입력·보간 경로를 호출한다. */
    MvpGameScreen(LongSupplier clock, boolean animate) {
        requireEdt();
        this.clock = Objects.requireNonNull(clock);
        this.animate = animate;
        sprites = new MvpSprites();
        renderer = new MvpArenaRenderer(sprites);
        root.setName("mvpGameScreen");
        root.setBackground(BACKGROUND);
        root.setBorder(BorderFactory.createEmptyBorder(18, 20, 12, 20));
        root.setPreferredSize(new Dimension(1040, 826));
        root.setMinimumSize(new Dimension(760, 560));
        root.setFocusable(true);
        root.setFocusTraversalKeysEnabled(false);
        JPanel header = new JPanel(new BorderLayout(0, 14));
        header.setOpaque(false);
        JLabel title = label("gameTitle", "The Binding of Boogi");
        title.setFont(sprites.font(22));
        selfLabel.setFont(sprites.font(12));
        selfLabel.setForeground(new Color(72, 222, 190));
        header.add(title, BorderLayout.WEST);
        header.add(selfLabel, BorderLayout.EAST);
        JPanel status = new JPanel(new FlowLayout(FlowLayout.LEFT, 20, 0));
        status.setOpaque(false);
        for (JLabel item : new JLabel[] {stageLabel, healthLabel, matchGoldLabel, phaseLabel, dungeonLabel, lobbyLabel}) {
            item.setFont(sprites.font(12)); status.add(item);
        }
        header.add(status, BorderLayout.SOUTH);
        root.add(header, BorderLayout.NORTH);
        canvas.setName("gameArena");
        canvas.setFocusable(true);
        canvas.setFocusTraversalKeysEnabled(false);
        root.add(canvas, BorderLayout.CENTER);
        footer.setOpaque(false);
        footer.setFont(sprites.font(13));
        controls.setFont(sprites.font(12));
        inputLabel.setFont(sprites.font(11));
        inputLabel.setForeground(new Color(247, 188, 81));
        footer.add(controls, BorderLayout.WEST); footer.add(inputLabel, BorderLayout.EAST);
        chatInput.setName("gameChatInput");
        chatInput.setFont(footer.getFont());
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
        root.add(footer, BorderLayout.SOUTH);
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
        if (roomChanged || latest.game().phase() != next.game().phase()) {
            clearInput(false);
            closeMap();
            presentation.reset();
            if (bossDefeated) {
                renderer.resetForBossClear(now);
            } else if (roomChanged || renderer.bossDefeatMillisRemaining(now) == 0) { renderer.reset(); }
        } else if (bossDefeated) { renderer.resetForBossClear(now); }
        latest = next;
        dungeon = nextDungeon;
        updateControls();
        roomId = next.roomId();
        if (!canPlay()) { clearInput(false); }
        presentation.accept(next.game(), now);
        renderer.accept(next.game(), self, now);
        updateLabels();
        if (!timer.isRunning()) { canvas.repaint(); }
    }

    @Override
    public int resultAnimationMillisRemaining() {
        requireEdt();
        return renderer.bossDefeatMillisRemaining(clock.getAsLong());
    }

    @Override
    public void enableChat(Predicate<String> send) {
        requireEdt();
        chatSender = Objects.requireNonNull(send);
        chatInput.setVisible(true);
        footer.setBorder(BorderFactory.createEmptyBorder(CHAT_VISIBLE_LINES * footer.lineHeight() + 4, 0, 0, 0));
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
        matchGoldLabel.setText("경기 골드 " + gold);
    }

    private void submitChat() {
        String text = chatInput.getText().strip();
        if (text.isEmpty() || chatSender != null && chatSender.test(text)) {
            chatInput.setText("");
            root.requestFocusInWindow();
        }
    }

    private boolean inShop() { return dungeon != null && dungeon.currentRoom().kind() == DungeonLayout.Kind.SHOP; }

    private void updateControls() {
        boolean exitOpen = dungeon != null && latest != null && dungeon.stageExitOpen(latest.game().phase());
        controls.setText(CONTROL_HINT + (dungeon == null ? "" : (exitOpen ? "     문으로 돌아가기 · 계단으로 내려가기" : "     열린 문으로 이동") + "     Tab 지도")
                + (chatSender == null ? "" : "     Enter 채팅")
                + (inShop() ? "     E 체력 +" + MvpGameModule.SHOP_HEAL + " (" + MvpGameModule.HEAL_PRICE + " G)" : ""));
    }

    @Override
    public void leaveRoom() {
        requireEdt();
        clearInput(true);
        timer.stop();
        self = null; roomId = null; input = null; lobby = null;
        chatSender = null;
        chatHistory.clear();
        renderer.clearChat();
        renderer.setOutfits(java.util.Map.of());
        chatInput.setText("");
        chatInput.setVisible(false);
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
        latest = null; dungeon = null; presentation.reset(); renderer.reset();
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
                    else if (dungeon != null && canPlay()) {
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
        KeyStroke buy = KeyStroke.getKeyStroke(KeyEvent.VK_E, 0);
        root.getInputMap(JComponent.WHEN_FOCUSED).put(buy, "buy-heal");
        root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(buy, "buy-heal");
        root.getActionMap().put("buy-heal", new AbstractAction() {
            private static final long serialVersionUID = 1L;
            @Override public void actionPerformed(ActionEvent event) {
                if (canPlay() && !textEntryFocused() && inShop()) { send(new GameInput.BuyHeal()); }
            }
        });
        for (int key : new int[] {KeyEvent.VK_W, KeyEvent.VK_A, KeyEvent.VK_S, KeyEvent.VK_D,
                KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT}) {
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

    /** 표시 타이머와 별개로 이동과 공격 요청의 최대 갱신 빈도를 제한한다. */
    void pulse() {
        requireEdt();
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
        canvas.repaint();
    }

    private boolean send(GameInput message) {
        if (input != null && input.send(message)) { inputLabel.setText(""); return true; }
        clearInput(false);
        inputLabel.setText("입력을 전달할 수 없습니다");
        return false;
    }

    private void clearInput(boolean sendStop) {
        GameInput.Move move = movement();
        boolean wasMoving = move.dx() != 0 || move.dy() != 0;
        held.clear();
        updateInputPose();
        if (sendStop && wasMoving && input != null) { input.send(new GameInput.Move(0, 0)); }
        inputLabel.setText("");
    }

    private boolean canPlay() {
        return !expandedMap && input != null && latest != null && lobby != null && lobby.phase() == LobbySnapshot.Phase.PLAYING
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
        for (int pressed : held) { if (!movementKey(pressed)) { key = pressed; } }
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
        healthLabel.setText(game == null ? "체력 —" : game.players().stream().filter(p -> p.playerId().equals(self))
                .map(p -> "체력 " + p.hp() + " / " + p.maxHp()).findFirst().orElse("체력 —"));
        phaseLabel.setText(game == null ? "게임 대기 중" : switch (game.phase()) {
            case RUNNING -> "플레이 중";
            case TRANSITION -> "다음 스테이지 준비 중";
            case CLEARED -> "클리어";
            case FAILED -> "전원 쓰러짐";
            case ABORTED -> "경기 취소";
        });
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

    private final class Footer extends JPanel {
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
            int y = (CHAT_VISIBLE_LINES - visible) * lineHeight() + metrics.getAscent();
            for (String line : chatHistory) {
                if (hidden > 0) { hidden--; continue; }
                g.drawString(MvpArenaRenderer.fitChatLine(metrics, line, getWidth()), 0, y);
                y += lineHeight();
            }
        }

        @Override public String getToolTipText(MouseEvent event) {
            if (chatHistory.isEmpty() || event.getY() < 0 || event.getY() >= CHAT_VISIBLE_LINES * lineHeight()) { return null; }
            return chatHistory.stream().map(line -> line.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"))
                    .collect(Collectors.joining("<br>", "<html>", "</html>"));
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
                int headroom = dungeon == null ? ARENA_HEADROOM : MvpDoorArt.VIEW_MARGIN + 4;
                if (chatSender != null) { headroom = Math.max(headroom, ARENA_HEADROOM + CHAT_HEADROOM); }
                int displayHeight = room.height() + headroom + (dungeon == null ? ARENA_FOOTROOM : MvpDoorArt.VIEW_MARGIN);
                double scale = Math.min((double) getWidth() / displayWidth, (double) getHeight() / displayHeight);
                // 창의 남은 공간을 활용하고, nearest-neighbor로 도트의 경계를 유지한다.
                g.translate((getWidth() - room.width() * scale) / 2,
                        (getHeight() - displayHeight * scale) / 2 + headroom * scale);
                g.scale(scale, scale);
                renderer.paint(g, world, self, now, dungeon);
            } finally { g.dispose(); }
        }
    }
}
