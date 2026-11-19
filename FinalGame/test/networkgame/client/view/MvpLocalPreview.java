package networkgame.client.view;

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

import networkgame.game.api.GameDomainEvent;
import networkgame.game.api.GameModuleDriver;
import networkgame.game.api.GameSnapshot;
import networkgame.game.api.MatchPlan;
import networkgame.game.coop.MvpDungeonView;
import networkgame.game.coop.MvpGameModule;
import networkgame.protocol.LobbySnapshot;
import networkgame.protocol.VerifiedSnapshot;

// 게임 모듈과 Swing 화면을 로컬 드라이버로 이어 서버 없이 협동 화면을 조작해 볼 수 있게 한다.
/** 서버 대신 드라이버를 연결한 B의 수동 연습 창. 운영 클라이언트에 포함하지 않는 검사 코드다. */
public final class MvpLocalPreview {
    private MvpLocalPreview() { }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(MvpLocalPreview::open);
    }

    // 화면과 입력 연결을 준비하고, 타이머로 로컬 게임 틱을 진행한다.
    private static void open() {
        MvpGameScreen screen = new MvpGameScreen();
        Session session = new Session(screen);
        Timer simulation = new Timer(50, event -> session.step());
        JFrame frame = new JFrame("The Binding of Boogi · B 랜덤 맵 연습");
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.setLayout(new BorderLayout());
        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 9));
        toolbar.setBackground(new Color(234, 235, 220));
        toolbar.add(new JLabel("랜덤 맵 · 서버 연결 없음"));
        JComboBox<String> player = new JComboBox<>(new String[] {"P1", "P2"});
        toolbar.add(new JLabel("조작 플레이어")); toolbar.add(player);
        JButton restart = new JButton("다시 시작");
        toolbar.add(restart);
        JButton pause = new JButton("일시정지");
        toolbar.add(pause);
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
        frame.pack();
        frame.setMinimumSize(frame.getSize());
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        screen.component().requestFocusInWindow();
        simulation.start();
    }

    /** 순수 게임 드라이버와 실제 B 화면을 연결한다. 화면 검사도 같은 연결을 사용한다. */
    static final class Session {
        private final MvpGameScreen screen;
        private final MvpGameModule module;
        private final MatchPlan plan;
        private GameModuleDriver<MvpGameModule.State> driver;
        private String self = "P1";
        private String matchId;
        private long sequence;
        private boolean paused;

        Session(MvpGameScreen screen) { this(screen, MvpGameModule.randomRooms(), MvpGameModule.RANDOM_PLAN); }

        Session(MvpGameScreen screen, boolean fixedRooms) {
            this(screen, fixedRooms ? MvpGameModule.fixedRooms() : new MvpGameModule(),
                    fixedRooms ? MvpGameModule.DUNGEON_PLAN : MvpGameModule.PLAN);
        }

        private Session(MvpGameScreen screen, MvpGameModule module, MatchPlan plan) {
            this.screen = screen;
            this.module = module;
            this.plan = plan;
        }

        void restart() {
            screen.leaveRoom();
            paused = false;
            matchId = UUID.randomUUID().toString().replace("-", "");
            driver = new GameModuleDriver<>(module,
                    plan.setup("R1", matchId, List.of("P1", "P2"), 0));
            sequence = driver.setReady("P1", true).size() + driver.setReady("P2", true).size();
            attach();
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
        }
    }
}
