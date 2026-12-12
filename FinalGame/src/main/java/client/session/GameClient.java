import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Scanner;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.net.ssl.SSLSocket;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

public class GameClient implements AutoCloseable { // 서버 연결과 송수신을 관리하는 클라이언트
    static final String APP_VERSION = "1.0.0";
    private static final long PING_SAMPLE_MAX_AGE = TimeUnit.SECONDS.toNanos(15);

    private record Outbound(String text) { } // 송신 큐 항목; text가 null이면 송신 종료 신호
    private record PingSample(long millis, long receivedAt) { }

    private volatile Socket transport; // TLS 내부 잠금을 기다리지 않고 닫을 원본 TCP 연결
    private volatile SSLSocket socket; // 서버 인증과 암호화 통신에 사용할 소켓
    private final String host; // 접속할 서버 주소
    private final int port; // 접속할 서버 포트
    private final String expectedFingerprint; // 신뢰 경로로 배포한 서버 지문
    private final String protocolVersion;
    private final Consumer<String> onMessage; // 수신 메시지를 화면·콘솔에 전달하는 콜백
    private final Consumer<String> onClosed; // 연결 종료 사유를 전달하는 콜백
    private final BlockingQueue<Outbound> outgoing = new ArrayBlockingQueue<>(256); // 순서대로 보낼 메시지 대기열
    private final BlockingQueue<Long> pendingPings = new ArrayBlockingQueue<>(16); // PONG은 요청 순서대로 도착한다.
    private final AtomicBoolean closed = new AtomicBoolean(); // 중복 종료를 막는 연결 종료 여부
    private final AtomicBoolean started = new AtomicBoolean(); // 같은 클라이언트 객체의 중복 접속 방지
    private final AtomicBoolean tlsCleanupStarted = new AtomicBoolean(); // TLS 후속 정리 작업의 중복 실행 방지
    private final CountDownLatch finished = new CountDownLatch(1); // 콘솔 main의 연결 종료 대기 신호
    private volatile boolean connected; // 서버 접속 완료 여부
    private volatile Thread sender; // 소켓 쓰기를 전담하는 송신 Thread
    private volatile PingSample latestPing;
    private final GameSession session = new GameSession(); // 화면 전달 전 원장과 스냅샷 검증

    // 기본 프로토콜로 클라이언트 접속 정보를 설정한다.
    public GameClient(String host, int port, String expectedFingerprint,
            Consumer<String> onMessage, Consumer<String> onClosed) {
        this(host, port, expectedFingerprint, GameProtocol.VERSION, onMessage, onClosed);
    }

    // 지정한 프로토콜을 검사하고 접속 정보를 설정한다.
    public GameClient(String host, int port, String expectedFingerprint, String protocolVersion,
            Consumer<String> onMessage, Consumer<String> onClosed) {
        if (!protocolVersion.equals(GameProtocol.VERSION) && !RoomCodec.supports(protocolVersion)) {
            throw new IllegalArgumentException("Unsupported protocol version");
        }
        this.host = host;
        this.port = port;
        this.expectedFingerprint = expectedFingerprint == null ? "" : expectedFingerprint.trim();
        this.onMessage = onMessage;
        this.onClosed = onClosed;
        this.protocolVersion = protocolVersion;
    }

    // GUI에서는 Connection Thread가 호출한다. EDT에서 연결을 기다리지 않는다.
    public void connect() throws IOException { // 서버 지문·프로토콜 확인 후 송수신 Thread 시작
        if (!started.compareAndSet(false, true) || closed.get()) {
            throw new IOException("이미 사용했거나 취소한 연결입니다.");
        }
        try {
            var context = NetworkSecurity.clientContext(expectedFingerprint);
            Socket raw = new Socket(); // 연결 취소와 송수신 중단을 직접 처리할 TCP 소켓
            transport = raw;
            if (closed.get()) {
                closeTransport();
                throw new IOException("취소된 연결입니다.");
            }
            raw.connect(new InetSocketAddress(host, port), 3000);
            raw.setTcpNoDelay(true);
            SSLSocket secured = (SSLSocket) context // 인증서 지문을 확인할 TLS 소켓
                    .getSocketFactory().createSocket(raw, host, port, true);
            socket = secured;
            if (closed.get()) {
                closeTransport();
                closeTlsLater();
                throw new IOException("취소된 연결입니다.");
            }
            secured.setEnabledProtocols(new String[] {"TLSv1.3"});
            BoundedLineReader in = new BoundedLineReader(secured); // 길이·시간 제한으로 UTF-8 서버 메시지를 읽는 입력
            BufferedWriter out = new BufferedWriter(new OutputStreamWriter( // UTF-8 요청 메시지를 보내는 출력
                    secured.getOutputStream(), StandardCharsets.UTF_8));
            String welcome = handshake(secured, in, out);
            if (closed.get()) {
                throw new IOException("취소된 연결입니다.");
            }
            receive(welcome);
            if (closed.get()) { throw new IOException("잘못된 서버 응답"); }
            connected = true;
            sender = new Thread(() -> writeMessages(out), "NetworkSender");
            sender.setDaemon(true);
            Thread receiver = new Thread(new ClientReceiver(in, this), "NetworkReceiver"); // 서버 메시지 수신 전담 Thread
            receiver.setDaemon(true);
            sender.start();
            receiver.start();
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            stopRunning("서버 인증 또는 fingerprint 확인 실패");
            throw new IOException("서버 인증 또는 fingerprint를 확인하세요.");
        } catch (IOException e) {
            stopRunning(e.getMessage());
            throw e;
        }
    }

    private String handshake(SSLSocket secured, BoundedLineReader in, BufferedWriter out) throws IOException, GeneralSecurityException { // TLS와 프로토콜 handshake 전체를 제한 시간 안에 완료
        CountDownLatch completed = new CountDownLatch(1); // 인증 종료를 시간 감시 Thread에 전달하는 신호
        AtomicBoolean expired = new AtomicBoolean(); // TLS 또는 프로토콜 handshake의 전체 제한 시간 초과 여부
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(GameProtocol.HANDSHAKE_TIMEOUT_MS); // 인증 완료의 절대 시한
        Thread watchdog = new Thread(() -> { // 멈춘 TLS 읽기·쓰기까지 소켓 종료로 취소하는 시간 감시
            try {
                long remaining = deadline - System.nanoTime(); // 인증에 남은 전체 대기 시간
                if (remaining <= 0 || !completed.await(remaining, TimeUnit.NANOSECONDS)) {
                    expired.set(true);
                    closeTransport();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "AuthenticationTimeout");
        watchdog.setDaemon(true);
        watchdog.start();
        try {
            secured.setSoTimeout(GameProtocol.HANDSHAKE_TIMEOUT_MS);
            secured.startHandshake();
            out.write("HELLO|" + protocolVersion + "\n");
            out.flush();
            String welcome = in.readLine((int) Math.max(1,
                    TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())));
            if ("ERROR|PROTOCOL_MISMATCH".equals(welcome)) {
                throw new IOException("서버와 클라이언트의 프로토콜 버전이 다릅니다. 같은 버전으로 실행하세요.");
            }
            String identityPattern = RoomCodec.supports(protocolVersion) ? "[0-9a-f]{32}" : "P[1-9][0-9]{0,18}";
            if (welcome == null || !welcome.matches("WELCOME\\|" + protocolVersion + "\\|" + identityPattern)) {
                throw new IOException("서버 프로토콜 버전 또는 WELCOME 응답이 올바르지 않습니다.");
            }
            if (expired.get() || System.nanoTime() >= deadline) {
                throw new IOException("인증 제한 시간 초과");
            }
            return welcome;
        } finally {
            completed.countDown();
            watchdog.interrupt();
        }
    }

    public boolean send(String message) { // 한 줄 메시지를 송신 큐에 등록하고 성공 여부 반환
        if (!NetworkSecurity.validFrame(message)) {
            throw new IllegalArgumentException("메시지 길이와 문자를 확인하세요.");
        }
        return isRunning() && outgoing.offer(new Outbound(message));
    }

    private void writeMessages(BufferedWriter out) { // 송신 Thread에서 메시지 전송과 출력 종료 처리
        boolean measurePing = RoomCodec.supports(protocolVersion);
        try {
            while (isRunning()) {
                Outbound message = outgoing.poll(GameProtocol.HEARTBEAT_INTERVAL_MS, TimeUnit.MILLISECONDS); // 대기 중인 요청 또는 연결 확인 시점
                String frame = message == null ? "PING" : message.text() == null ? "bye" : message.text();
                if (measurePing && frame.equals("PING") && !pendingPings.offer(System.nanoTime())) { continue; }
                out.write(frame);
                out.write("\n");
                out.flush();
                if (message != null && message.text() == null) {
                    return;
                }
            }
        } catch (IOException | InterruptedException e) {
            stopRunning("송신 연결 종료");
        }
    }

    boolean isRunning() { // 접속이 완료되어 통신 가능한지 확인
        return connected && !closed.get();
    }

    // 유효한 최근 서버 왕복 시간을 밀리초로 반환한다.
    long pingMillis() {
        PingSample sample = latestPing;
        if (sample == null || !isRunning() || System.nanoTime() - sample.receivedAt() >= PING_SAMPLE_MAX_AGE) { return -1; }
        return sample.millis();
    }

    void receive(String message) { // 무결성 검증을 통과한 메시지만 화면·콘솔에 전달
        if (message.equals("PONG")) {
            Long sentAt = pendingPings.poll();
            if (sentAt != null) {
                long now = System.nanoTime();
                latestPing = new PingSample(TimeUnit.NANOSECONDS.toMillis(now - sentAt), now);
            }
            return;
        }
        try {
            if (protocolVersion.equals(GameProtocol.VERSION)) { session.receive(message); }
            else { RoomCodec.checkedFrame(message); } // 타입·원장 검증은 RoomClientSession이 담당한다.
        } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
            stopRunning("게임 상태·원장 무결성 검증 실패: 재접속이 필요합니다.");
            return;
        }
        onMessage.accept(message);
    }

    void stopRunning(String reason) { // 연결을 한 번만 정리하고 종료 사유·완료 신호 전달
        if (closed.compareAndSet(false, true)) {
            connected = false;
            closeTransport();
            closeTlsLater();
            if (sender != null) {
                sender.interrupt();
            }
            try {
                onClosed.accept(reason);
            } finally {
                finished.countDown();
            }
        }
    }

    private void closeTransport() { // TLS 쓰기 잠금을 기다리지 않고 원본 TCP를 닫아 송수신 중단
        Socket current = transport; // 종료 시점에 생성되어 있는 원본 TCP 소켓
        if (current != null) {
            try {
                current.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void closeTlsLater() { // TLS 종료 알림과 내부 정리는 EDT 밖에서 한 번만 수행
        SSLSocket current = socket; // 비동기로 후속 정리할 TLS 소켓
        if (current != null && tlsCleanupStarted.compareAndSet(false, true)) {
            Thread.ofVirtual().name("TLSCleanup").start(() -> {
                try {
                    current.close();
                } catch (IOException ignored) {
                }
            });
        }
    }

    @Override
    public void close() { // 외부 요청으로 연결 종료
        stopRunning("연결 종료");
    }

    public static void main(String[] args) { // GUI 런처에서도 CLI 실패를 오류 코드로 끝내고 대화상자 대기를 방지
        ConsoleIO.configure();
        try { runApplication(args); }
        catch (Exception e) {
            System.err.println("클라이언트 실행 실패: " + e.getMessage());
            System.exit(1);
        }
    }

    private static void runApplication(String[] args) throws Exception { // 중앙 설정과 명시한 실행 인수로 GUI·콘솔 분기
        boolean console = false;
        boolean legacy = false;
        String roomVersion = RoomCodec.DUNGEON_VERSION;
        int offset = 0;
        while (offset < args.length && args[offset].startsWith("--")) {
            switch (args[offset++]) {
                case "--console" -> console = true;
                case "--legacy" -> legacy = true;
                case "--v7" -> roomVersion = RoomCodec.VERSION;
                case "--v8" -> roomVersion = RoomCodec.DUNGEON_VERSION;
                case "--v9" -> roomVersion = RoomCodec.ITEM_VERSION;
                default -> throw new IllegalArgumentException("지원하지 않는 클라이언트 옵션");
            }
        }
        String host = args.length > offset ? args[offset] : ConnectionSettings.clientHost(); // 실행 시 지정한 서버 주소
        int port = args.length > offset + 1 ? Integer.parseInt(args[offset + 1]) : ConnectionSettings.clientPort(); // 실행 시 사용할 포트
        String fingerprint = args.length > offset + 2 ? args[offset + 2] : ConnectionSettings.fingerprint();
        if (console) {
            runConsole(host, port, fingerprint);
        } else {
            boolean useLegacy = legacy;
            String version = roomVersion;
            SwingUtilities.invokeLater(() -> (useLegacy ? createWindow(host, port, fingerprint)
                    : createRoomWindow(host, port, fingerprint, version)).setVisible(true));
        }
    }

    // 로그인과 방 선택을 담당하는 Swing 창을 만든다.
    static JFrame createRoomWindow(String host, int port, String fingerprint, String version) {
        JFrame window = new JFrame("The Binding of Boogi");
        setWindowIcon(window);
        window.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        window.setResizable(false);
        new RoomTitleEntry(window, host, port, fingerprint, version);
        window.pack();
        window.setLocationByPlatform(true);
        return window;
    }

    static JFrame createWindow(String host, int port, String fingerprint) { // 설정한 서버 지문을 사용하는 게임 창 생성
        GameClientPanel panel = new GameClientPanel(host, port, fingerprint); // 입력·채팅·플레이어 표시를 담당하는 화면
        JFrame window = new JFrame("Network Game · Secure Connection"); // 게임 화면을 담는 최상위 창
        setWindowIcon(window);
        window.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        window.add(panel);
        window.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) { // 창을 닫을 때 서버 연결 정리
                panel.disconnect();
            }
        });
        window.pack();
        window.setMinimumSize(window.getSize());
        window.setLocationByPlatform(true);
        return window;
    }

    private static void setWindowIcon(JFrame window) {
        var icon = RoomMenuAssets.image("ui/app/boogi-icon.png");
        if (icon != null) { window.setIconImage(icon); }
    }

    private static void runConsole(String host, int port, String fingerprint) throws Exception { // 콘솔 입력을 전송하고 연결 종료까지 대기
        try (GameClient client = new GameClient(host, port, fingerprint, // 콘솔에서 사용할 클라이언트 연결
                message -> System.out.println("서버 : " + message), System.out::println)) {
            client.connect();
            System.out.println("서버에 연결됨. 메시지 또는 MOVE|playerId|x|y 입력 (종료: bye)");
            Thread console = new Thread(() -> { // 키보드 입력과 요청 전송을 담당하는 Thread
                // System.in은 JVM의 공용 입력이므로 닫지 않는다.
                Scanner scanner = new Scanner(System.in, ConsoleIO.charset()); // 콘솔 또는 UTF-8 파이프 입력에 맞춘 수신기
                while (client.isRunning() && scanner.hasNextLine()) {
                    String message = scanner.nextLine(); // 사용자가 입력한 메시지 한 줄
                    try {
                        if (!client.send(message)) {
                            client.stopRunning("송신 대기열 초과 또는 연결 종료");
                            return;
                        }
                    } catch (IllegalArgumentException e) {
                        System.out.println("메시지 길이와 문자를 확인하세요.");
                        continue;
                    }
                    if (message.equalsIgnoreCase("bye")) {
                        return;
                    }
                }
                if (client.isRunning() && !client.outgoing.offer(new Outbound(null))) {
                    client.stopRunning("송신 대기열 초과");
                }
            }, "ConsoleSender");
            console.setDaemon(true);
            console.start();
            client.finished.await();
        }
    }
}
