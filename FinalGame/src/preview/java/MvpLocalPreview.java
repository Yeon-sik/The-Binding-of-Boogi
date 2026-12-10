import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.UUID;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** 서버 대신 드라이버를 연결한 B의 수동 연습 창. 운영 클라이언트에 포함하지 않는 검사 코드다. */
public final class MvpLocalPreview {
    private MvpLocalPreview() { }

    public static void main(String[] args) {
        if (args.length > 1) { throw new IllegalArgumentException("Use MvpLocalPreview [room template ID | --boss | --claude | --items]"); }
        boolean claude = args.length == 1 && args[0].equals("--claude");
        boolean items = args.length == 1 && args[0].equals("--items");
        boolean boss = claude || args.length == 1 && args[0].equals("--boss");
        MvpRoomTemplate template = args.length == 0 || boss || items ? null : MvpRoomTemplate.valueOf(args[0]);
        if (template != null) {
            if (!MvpRoomTemplate.availableFor(DungeonLayout.Kind.NORMAL).contains(template)) {
                throw new IllegalArgumentException("This room template is no longer selectable: " + template.name());
            }
            MvpRoomTemplate.forCell(new DungeonLayout.Cell("FIGHT_1", DungeonLayout.Kind.NORMAL, 0, 0, -1, template.name()));
        }
        SwingUtilities.invokeLater(() -> open(template, boss, claude, items));
    }

    private static void open(MvpRoomTemplate template, boolean boss, boolean claude, boolean items) {
        MvpGameScreen screen = new MvpGameScreen();
        Session session = items ? Session.itemPractice(screen) : claude ? Session.claudePractice(screen) : boss ? Session.bossPractice(screen) : template == null ? new Session(screen) : new Session(screen, template);
        Timer simulation = new Timer(50, event -> session.step());
        JFrame frame = new JFrame(items ? "The Binding of Boogi · 아이템 연습" : claude ? "The Binding of Boogi · 클로드 보스 연습" : boss ? "The Binding of Boogi · VS Code 보스 연습" : template == null ? "The Binding of Boogi · B 랜덤 맵 연습"
                : "The Binding of Boogi · B 방 배치 연습");
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.setLayout(new BorderLayout());
        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 9));
        toolbar.setBackground(new Color(234, 235, 220));
        toolbar.add(new JLabel(items ? "아이템 연습 · 황금방에서 시작 · E 획득" : claude ? "클로드 보스 연습 · 서버 연결 없음" : boss ? "VS Code 보스 연습 · 서버 연결 없음" : template == null ? "랜덤 맵 · 서버 연결 없음" : "방 배치 연습"));
        JComboBox<String> player = new JComboBox<>(new String[] {"P1", "P2"});
        toolbar.add(new JLabel("조작 플레이어")); toolbar.add(player);
        JButton restart = new JButton("다시 시작");
        toolbar.add(restart);
        JButton pause = new JButton("일시정지");
        toolbar.add(pause);
        if (template != null) {
            JComboBox<MvpRoomTemplate> rooms = new JComboBox<>(MvpRoomTemplate.availableFor(DungeonLayout.Kind.NORMAL)
                    .toArray(MvpRoomTemplate[]::new));
            rooms.setSelectedItem(template);
            rooms.setRenderer(new javax.swing.DefaultListCellRenderer() {
                private static final long serialVersionUID = 1L;
                @Override public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> list, Object value,
                        int index, boolean selected, boolean focused) {
                    var component = super.getListCellRendererComponent(list, value, index, selected, focused);
                    if (value instanceof MvpRoomTemplate room) { setText(room.label() == null ? room.name() : room.label()); }
                    return component;
                }
            });
            toolbar.add(new JLabel("방 선택")); toolbar.add(rooms);
            rooms.addActionListener(event -> {
                simulation.stop(); session.selectTemplate((MvpRoomTemplate) rooms.getSelectedItem());
                pause.setText("계속하기"); screen.component().requestFocusInWindow();
            });
        }
        frame.add(toolbar, BorderLayout.NORTH);
        frame.add(screen.component(), BorderLayout.CENTER);
        restart.addActionListener(event -> {
            session.restart(); simulation.start(); pause.setText("일시정지"); screen.component().requestFocusInWindow();
        });
        pause.addActionListener(event -> {
            if (simulation.isRunning()) { simulation.stop(); session.setPaused(true); pause.setText("계속하기"); }
            else { session.setPaused(false); simulation.start(); pause.setText("일시정지"); }
            screen.component().requestFocusInWindow();
        });
        player.addActionListener(event -> {
            session.select((String) player.getSelectedItem());
            screen.component().requestFocusInWindow();
        });
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent event) { simulation.stop(); screen.leaveRoom(); }
        });
        session.restart();
        if (template != null || boss || items) { session.setPaused(true); pause.setText("계속하기"); }
        frame.pack();
        frame.setMinimumSize(frame.getSize());
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        screen.component().requestFocusInWindow();
        if (template == null && !boss) { simulation.start(); }
    }

    /** 순수 게임 드라이버와 실제 B 화면을 연결한다. 화면 검사도 같은 연결을 사용한다. */
    static final class Session {
        private final MvpGameScreen screen;
        private MvpGameModule module;
        private final MatchPlan plan;
        private MvpRoomTemplate previewTemplate;
        private final String practiceRoom;
        private GameModuleDriver<MvpGameModule.State> driver;
        private String self = "P1";
        private String matchId;
        private long sequence;
        private boolean paused;

        Session(MvpGameScreen screen) { this(screen, MvpGameModule.randomRooms(), MvpGameModule.RANDOM_PLAN); }

        Session(MvpGameScreen screen, MvpRoomTemplate template) {
            this(screen, MvpGameModule.roomPractice(template), MvpGameModule.RANDOM_PLAN, template);
        }

        static Session bossPractice(MvpGameScreen screen) {
            return new Session(screen, MvpGameModule.bossPractice(), MvpGameModule.RANDOM_PLAN, null, "BOSS");
        }

        static Session claudePractice(MvpGameScreen screen) {
            return new Session(screen, MvpGameModule.claudePractice(), MvpGameModule.RANDOM_PLAN, null, "BOSS");
        }

        static Session itemPractice(MvpGameScreen screen) {
            return new Session(screen, MvpGameModule.itemPractice(), MvpGameModule.ITEM_PLAN, null, "GOLD");
        }

        Session(MvpGameScreen screen, boolean fixedRooms) {
            this(screen, fixedRooms ? MvpGameModule.fixedRooms() : new MvpGameModule(),
                    fixedRooms ? MvpGameModule.DUNGEON_PLAN : MvpGameModule.PLAN);
        }

        private Session(MvpGameScreen screen, MvpGameModule module, MatchPlan plan) {
            this(screen, module, plan, null);
        }

        private Session(MvpGameScreen screen, MvpGameModule module, MatchPlan plan, MvpRoomTemplate previewTemplate) {
            this(screen, module, plan, previewTemplate, previewTemplate == null ? null : "FIGHT_1");
        }

        private Session(MvpGameScreen screen, MvpGameModule module, MatchPlan plan, MvpRoomTemplate previewTemplate, String practiceRoom) {
            this.screen = screen;
            this.module = module;
            this.plan = plan;
            this.previewTemplate = previewTemplate;
            this.practiceRoom = practiceRoom;
        }

        void restart() {
            screen.leaveRoom();
            paused = false;
            matchId = previewTemplate == null ? UUID.randomUUID().toString().replace("-", "")
                    : "%032x".formatted(previewSeed(previewTemplate));
            driver = new GameModuleDriver<>(module,
                    plan.setup("R1", matchId, List.of("P1", "P2"), 0));
            sequence = driver.setReady("P1", true).size() + driver.setReady("P2", true).size();
            if (practiceRoom != null) { enterPreviewRoom(); }
            attach();
        }

        private static long previewSeed(MvpRoomTemplate template) {
            MvpRoomTemplate.forCell(new DungeonLayout.Cell("FIGHT_1", DungeonLayout.Kind.NORMAL, 0, 0, -1, template.name()));
            return template.ordinal() + 1;
        }

        void selectTemplate(MvpRoomTemplate template) {
            if (previewTemplate == null) { throw new IllegalStateException("Not a room practice session"); }
            previewTemplate = template;
            module = MvpGameModule.roomPractice(template);
            restart(); setPaused(true);
        }

        // 실제 시작방에서 문을 통과한다. 상태나 몬스터 좌표를 덮어쓰지 않는다.
        private void enterPreviewRoom() {
            int targetY = MvpRoomGrid.DUNGEON.centerY() - MvpGameRules.PLAYER_SIZE / 2;
            boolean aligned = false;
            for (int tick = 0; tick < 160 && snapshot().roomVisit().roomId().equals("START"); tick++) {
                GameSnapshot.Player player = snapshot().players().getFirst();
                if (Math.abs(player.y() - targetY) <= 12) { aligned = true; }
                driver.submit("P1", aligned ? new GameInput.Move(1, 0)
                        : new GameInput.Move(0, Integer.signum(targetY - player.y())));
                sequence += driver.step().size();
            }
            if (!snapshot().roomVisit().roomId().equals(practiceRoom)) {
                throw new IllegalStateException("Could not enter the practice room");
            }
        }

        void select(String playerId) {
            if (!List.of("P1", "P2").contains(playerId)) { throw new IllegalArgumentException("Unknown preview player"); }
            screen.leaveRoom();
            self = playerId;
            if (driver != null) { attach(); }
        }

        List<GameDomainEvent> step() {
            if (paused) { return List.of(); }
            List<GameDomainEvent> events = driver.step();
            sequence += events.size();
            publish();
            return events;
        }

        GameSnapshot snapshot() { return driver.snapshot().orElseThrow(); }

        MvpDungeonView dungeon() { return driver.snapshot(module::dungeonSnapshot).orElseThrow(); }

        void setPaused(boolean value) {
            screen.leaveRoom();
            paused = value;
            attach();
        }

        private void attach() {
            String actor = self;
            screen.enterRoom(actor, input -> {
                if (paused || snapshot().phase() != GameSnapshot.Phase.RUNNING) { return false; }
                driver.submit(actor, input);
                return true;
            });
            publish();
        }

        private void publish() {
            GameSnapshot game = snapshot();
            screen.showLobby(new LobbySnapshot("R1", game.phase().terminal()
                    ? LobbySnapshot.Phase.WAITING : LobbySnapshot.Phase.PLAYING,
                    List.of(new LobbySnapshot.Member("P1", !game.phase().terminal()),
                            new LobbySnapshot.Member("P2", !game.phase().terminal()))));
            // 로컬 시연에서만 사용하는 형식상 봉투다. 실제 원장 검증 또는 서버 인증의 증거가 아니다.
            VerifiedSnapshot envelope = new VerifiedSnapshot(1, "R1", matchId, plan.rulesVersion(),
                    sequence, "0".repeat(64), game);
            screen.showGame(envelope);
            screen.showMatchGold(game.players().stream().filter(player -> player.playerId().equals(self))
                    .findFirst().map(GameSnapshot.Player::gold).orElse(0L));
        }
    }
}
