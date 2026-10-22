import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.event.ActionEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

public final class SecurityAcceptanceTest { // 실제 로컬 TLS 연결로 배포 전 보안과 게임 회귀를 검증
    private static int passed; // 완료한 검증 묶음 수

    private SecurityAcceptanceTest() { } // 테스트 유틸리티 생성 방지

    public static void main(String[] args) throws Exception { // 서버와 여러 클라이언트의 보안 수락 시험 실행
        Path artifacts = args.length == 0 // 로그와 Swing 렌더 결과 저장 위치
                ? Path.of("FinalGame", "build", "security-" + System.currentTimeMillis()) : Path.of(args[0]);
        Files.createDirectories(artifacts);
        sharedValidation();
        try (Fixture fixture = new Fixture(8)) { // 기본 localhost 서버와 시험 스레드
            protocolAndIsolation(fixture);
            authenticationDeadlines(fixture);
            guiClients(fixture, artifacts);
            fixture.checkHealthy();
        }
        capacityLimit();
        hostileServer();
        stalledWriterCancellation();
        Files.writeString(artifacts.resolve("result.txt"), "PASS: " + passed
                + " groups; TLS 1.3; loopback only; multiple clients; no firewall changes\n");
        System.out.println("ALL SECURITY ACCEPTANCE TESTS PASSED: " + passed);
        System.out.println("ARTIFACTS=" + artifacts.toAbsolutePath());
    }

    private static void sharedValidation() throws Exception { // 참가 코드와 프레임 제한의 경계 조건 검사
        check(NetworkSecurity.validFrame("한글 | hello 😀"), "valid Unicode frame");
        check(!NetworkSecurity.validFrame("a\nb"), "newline injection rejected");
        check(!NetworkSecurity.validFrame("a\u0000b"), "control character rejected");
        check(!NetworkSecurity.validFrame("\ud800"), "broken surrogate rejected");
        check(NetworkSecurity.validFrame("x".repeat(4096)), "exact byte limit");
        check(!NetworkSecurity.validFrame("가".repeat(1366)), "UTF-8 byte limit");
        try {
            NetworkSecurity.parseJoinCode("missing");
            throw new AssertionError("missing code accepted");
        } catch (IllegalArgumentException expected) {
            check(!expected.getMessage().contains("missing"), "secret not echoed");
        }
        RateLimiter limiter = new RateLimiter(2, 1); // 순간 요청 제한 검증기
        check(limiter.allow() && limiter.allow() && !limiter.allow(), "burst limit");
        for (String invalid : List.of("0.0.0.0", "8.8.8.8", "localhost", "::")) { // 외부 전체 노출이나 임의 DNS 바인딩 시도
            try (GameServer ignored = new GameServer(invalid, 0, 8)) { // 생성 자체가 거절되어야 하는 서버
                throw new AssertionError("invalid bind accepted: " + invalid + ":" + ignored.port());
            } catch (IllegalArgumentException | IOException expected) {
                // 유효하지 않은 접속 범위는 서버를 열기 전에 거절한다.
            }
        }
        pass("frame boundaries, join-code validation, rate limit, unsafe bind rejected");
    }

    private static void protocolAndIsolation(Fixture fixture) throws Exception { // 여러 연결의 상태 공유와 악성 입력 격리 검증
        try (Peer a = fixture.peer(); Peer b = fixture.peer()) { // 같은 IP에서 독립적으로 인증한 두 참가자
            check(!a.playerId.equals(b.playerId), "separate player identities");
            check(a.socket.getSession().getProtocol().equals("TLSv1.3"), "TLS 1.3 negotiated");
            a.send("CHAT|안녕하세요 | 보안 연결");
            a.expect("CHAT|" + a.playerId + "|안녕하세요 | 보안 연결");
            b.expect("CHAT|" + a.playerId + "|안녕하세요 | 보안 연결");
            a.send("MOVE|" + a.playerId + "|112|80");
            a.expect("STATE|" + a.playerId + "|112|80");
            b.expect("STATE|" + a.playerId + "|112|80");
            a.send("MOVE|" + b.playerId + "|112|80");
            a.expect("ERROR|PLAYER_MISMATCH");
            a.send("MOVE|" + a.playerId + "|99999999999999|80");
            a.expectPrefix("ERROR|");
            a.send("MOVE|" + a.playerId + "|-1|80");
            a.expectPrefix("ERROR|");
            try (Peer later = fixture.peer()) { // 중간 참가자의 초기 상태 확인
                check(later.initial.contains("STATE|" + a.playerId + "|112|80"), "late join snapshot");
            }
            pass("same-PC multi-client TLS, Korean chat, movement, identity checks, late join");

            String code = fixture.server.joinCode(); // 인증 실패 시험에 사용하는 현재 참가 정보
            NetworkSecurity.JoinCode parsed = NetworkSecurity.parseJoinCode(code); // 지문과 토큰 분리
            String wrongToken = "AUTH|1|" + "A".repeat(32); // 정확한 서버에 잘못된 참가 비밀 전달
            for (String request : List.of(wrongToken, "AUTH|999|" + parsed.token(), "MOVE|P1|10|10")) { // 인증·버전·인증 전 명령 검사
                try (Peer outsider = fixture.unauthenticated()) { // 아직 플레이어로 등록되지 않은 연결
                    outsider.send(request);
                    outsider.expectClosedWithoutState();
                }
            }
            String badFingerprint = (parsed.fingerprint().charAt(0) == '0' ? "1" : "0") // 서버 지문 한 글자를 바꾼 코드
                    + parsed.fingerprint().substring(1);
            try (GameClient outsider = new GameClient("127.0.0.1", fixture.server.port(), // 지문이 다른 서버에는 토큰도 보내지 않는 클라이언트
                    NetworkSecurity.joinCode(badFingerprint, parsed.token()), ignored -> { }, ignored -> { })) {
                try {
                    outsider.connect();
                    throw new AssertionError("wrong certificate accepted");
                } catch (IOException expected) {
                    check(!outsider.isRunning(), "failed pin leaves no live connection");
                }
            }
            assertPeerHealthy(a);
            pass("wrong token, protocol version, pre-auth command and wrong certificate denied");

            try (Peer attacker = fixture.peer()) { // 과대 프레임을 보내는 별도 연결
                attacker.raw("x".repeat(GameProtocol.MAX_FRAME_BYTES + 1).getBytes(StandardCharsets.UTF_8));
                attacker.expectClosed();
            }
            try (Peer attacker = fixture.peer()) { // UTF-8 규칙을 위반하는 별도 연결
                attacker.raw(new byte[] {(byte) 0xc3, 0x28, '\n'});
                attacker.expectClosed();
            }
            try (Peer attacker = fixture.peer()) { // 제어 문자로 프로토콜을 오염시키는 별도 연결
                attacker.raw(new byte[] {'x', 0, '\n'});
                attacker.expectClosed();
            }
            try (Peer attacker = fixture.peer()) { // 채팅 길이 초과 확인
                attacker.send("CHAT|" + "가".repeat(GameProtocol.MAX_CHAT_CHARS + 1));
                attacker.expectPrefix("ERROR|");
            }
            assertPeerHealthy(a);
            assertPeerHealthy(b);
            pass("oversized frame, malformed UTF-8, control bytes, chat length isolated");

            try (Peer attacker = fixture.peer()) { // 요청 폭주를 한 연결에서만 차단하는지 확인
                try {
                    attacker.raw(("MOVE|" + attacker.playerId + "|100|100\n").repeat(150)
                            .getBytes(StandardCharsets.UTF_8));
                } catch (IOException expected) {
                    // 송신 도중 서버가 먼저 차단해도 정상적인 방어 결과다.
                }
                attacker.expectClosed();
            }
            assertPeerHealthy(a);
            assertPeerHealthy(b);
            pass("request flood disconnected while normal peers remain usable");
            b.send("bye");
            b.expect("BYE");
            a.expect("LEFT|" + b.playerId);
            pass("orderly disconnect preserves other client");
        }
    }

    private static void authenticationDeadlines(Fixture fixture) throws Exception { // 핸드셰이크 정지와 느린 미완성 메시지의 시간 제한 검증
        try (Peer healthy = fixture.peer(); Socket silent = new Socket("127.0.0.1", fixture.server.port())) { // 정상 연결과 TLS를 시작하지 않는 연결
            silent.setSoTimeout(8000);
            assertPeerHealthy(healthy);
            long before = System.nanoTime(); // 인증 대기 종료 측정 시작
            try {
                int received = 0; // TLS 종료 알림을 포함한 수신 바이트 수
                while (silent.getInputStream().read() != -1) {
                    check(++received <= 1024, "only bounded TLS alert before close");
                }
            } catch (java.net.SocketException expected) {
                // 즉시 연결 재설정도 해당 연결만 종료한 결과다.
            }
            check(Duration.ofNanos(System.nanoTime() - before).toMillis() < 7500, "handshake deadline");
            assertPeerHealthy(healthy);
        }
        try (Peer healthy = fixture.peer(); Peer partial = fixture.unauthenticated()) { // TLS 이후 끝나지 않는 인증 메시지
            partial.raw("AUTH|1|".getBytes(StandardCharsets.UTF_8));
            partial.expectClosedWithoutState();
            assertPeerHealthy(healthy);
        }
        pass("silent handshake and incomplete authentication expire without blocking server");
    }

    private static void capacityLimit() throws Exception { // 인증 전 연결까지 포함한 최대 접속 수와 회수 확인
        try (Fixture fixture = new Fixture(2); Peer one = fixture.peer(); Peer two = fixture.peer()) { // 같은 PC에서 최대 두 명까지 허용
            try (Socket extra = new Socket("127.0.0.1", fixture.server.port())) { // 수용량을 초과하는 세 번째 연결
                extra.setSoTimeout(2000);
                try {
                    check(extra.getInputStream().read() == -1, "excess connection rejected");
                } catch (java.net.SocketException expected) {
                    // 연결 재설정도 초과 접속 거절이다.
                }
            }
            assertPeerHealthy(one);
            assertPeerHealthy(two);
            two.socket.close();
            one.expect("LEFT|" + two.playerId);
            Thread.sleep(100);
            try (Peer replacement = fixture.peer()) { // 종료한 연결의 허용량을 다시 사용
                check(!replacement.playerId.equals(two.playerId), "capacity released");
            }
        }
        pass("connection cap counts same-IP clients separately and releases capacity");
    }

    private static void guiClients(Fixture fixture, Path artifacts) throws Exception { // 실제 Swing 이벤트와 TLS 클라이언트의 회귀 검증
        GameClientPanel a = edt(() -> new GameClientPanel("127.0.0.1", fixture.server.port(), fixture.server.joinCode())); // 첫 번째 화면
        GameClientPanel b = edt(() -> new GameClientPanel("127.0.0.1", fixture.server.port(), fixture.server.joinCode())); // 두 번째 화면
        try {
            edt(() -> {
                button(a, "connect").doClick();
                button(b, "connect").doClick();
                return null;
            });
            await(() -> edt(() -> a.isReady() && b.isReady() && a.playersSnapshot().size() == 2
                    && a.playersSnapshot().equals(b.playersSnapshot())), 8000, "two GUI clients ready");
            String id = edt(a::localPlayerId); // 첫 번째 플레이어의 서버 ID
            PlayerState before = edt(() -> a.playersSnapshot().get(id)); // 입력 전 서버 확정 위치
            edt(() -> {
                a.getActionMap().get("right").actionPerformed(new ActionEvent(a, 0, "right"));
                check(before.equals(a.playersSnapshot().get(id)), "no optimistic position update");
                return null;
            });
            await(() -> edt(() -> a.playersSnapshot().get(id).x() == before.x() + GameProtocol.STEP
                    && a.playersSnapshot().equals(b.playersSnapshot())), 4000, "GUI movement relay");
            edt(() -> {
                field(a, "chatInput").setText("두 클라이언트 암호화 연결 성공");
                field(a, "chatInput").postActionEvent();
                return null;
            });
            await(() -> edt(() -> log(b).contains("두 클라이언트 암호화 연결 성공")), 4000, "GUI chat relay");
            String emojiChat = "😀".repeat(GameProtocol.MAX_CHAT_CHARS); // UTF-16 길이와 글자 수가 다른 채팅 경계값
            edt(() -> {
                field(a, "chatInput").setText(emojiChat);
                field(a, "chatInput").postActionEvent();
                return null;
            });
            await(() -> edt(() -> a.isReady() && b.isReady() && log(b).contains(emojiChat)),
                    4000, "200 emoji characters do not disconnect GUI clients");
            edt(() -> {
                field(a, "chatInput").setText("x".repeat(201));
                field(a, "chatInput").postActionEvent();
                check(field(a, "chatInput").getText().length() == 201, "rejected chat stays editable");
                field(a, "chatInput").setText("");
                return null;
            });
            edt(() -> { button(a, "disconnect").doClick(); return null; });
            await(() -> edt(() -> !a.isReady() && b.playersSnapshot().size() == 1), 4000, "GUI disconnect");
            edt(() -> { button(a, "connect").doClick(); return null; });
            await(() -> edt(() -> a.isReady() && a.playersSnapshot().size() == 2
                    && a.playersSnapshot().equals(b.playersSnapshot())), 8000, "GUI reconnect");
            check(!edt(a::localPlayerId).equals(id), "reconnect new identity");
            render(a, artifacts.resolve("secure-client-a.png"));
            render(b, artifacts.resolve("secure-client-b.png"));
            pass("two Swing clients: move/chat, rejected input, disconnect/reconnect, rendered PNGs");
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(GameProtocol.READ_TIMEOUT_MS + 3000L); // 유휴 제한보다 긴 heartbeat 시험 구간
            while (System.nanoTime() < deadline) {
                Thread.sleep(500);
                check(edt(() -> a.isReady() && b.isReady()), "heartbeat preserves idle clients");
            }
            pass("idle GUI clients stay connected beyond 30 seconds through heartbeat");
        } finally {
            edt(() -> { a.disconnect(); b.disconnect(); return null; });
        }
    }

    private static void hostileServer() throws Exception { // 인증한 서버에서도 과대 프레임은 클라이언트가 거절
        NetworkSecurity.Identity identity = NetworkSecurity.createIdentity(); // 시험용 서버 인증서
        String token = NetworkSecurity.newToken(); // 시험용 참가 비밀
        AtomicReference<Throwable> failure = new AtomicReference<>(); // 시험 서버 내부 실패 전달
        CountDownLatch closed = new CountDownLatch(1); // 클라이언트 종료 감지
        try (SSLServerSocket listener = (SSLServerSocket) identity.context().getServerSocketFactory()
                .createServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) { // 시험 PC에만 열리는 악성 응답 서버
            Thread sender = new Thread(() -> { // 지나치게 긴 메시지를 보내는 제어 가능한 서버
                try (SSLSocket socket = (SSLSocket) listener.accept()) { // 시험 대상 클라이언트 연결
                    socket.setSoTimeout(5000);
                    socket.startHandshake();
                    BoundedLineReader reader = new BoundedLineReader(socket); // 참가 요청을 제한해서 읽는 수신기
                    check(("AUTH|1|" + token).equals(reader.readLine(5000)), "test server receives expected auth");
                    OutputStream output = socket.getOutputStream(); // 시험용 서버 송신 스트림
                    output.write("AUTH_OK\n".getBytes(StandardCharsets.UTF_8));
                    output.flush();
                    output.write("x".repeat(4097).getBytes(StandardCharsets.UTF_8));
                    output.flush();
                    Thread.sleep(500);
                } catch (Throwable e) {
                    failure.set(e);
                }
            }, "HostileServerTest");
            sender.setDaemon(true);
            sender.start();
            try (GameClient client = new GameClient("127.0.0.1", listener.getLocalPort(), // 올바른 지문이라도 입력 크기는 검증하는 실제 클라이언트
                    NetworkSecurity.joinCode(identity.fingerprint(), token), ignored -> { }, ignored -> closed.countDown())) {
                client.connect();
                check(closed.await(5, TimeUnit.SECONDS), "client closes oversized server frame");
                check(!client.isRunning(), "client connection stopped");
            }
            sender.join(3000);
            if (failure.get() != null) {
                throw new AssertionError("hostile server fixture failed", failure.get());
            }
        }
        pass("client rejects oversized data even from the pinned server");
    }

    private static void assertPeerHealthy(Peer peer) throws Exception { // 다른 연결의 위반 이후 정상 통신 확인
        peer.send("PING");
        peer.expect("PONG");
    }

    private static void stalledWriterCancellation() throws Exception { // 상대가 읽지 않아도 GUI에서 연결 종료가 반환되는지 검증
        NetworkSecurity.Identity identity = NetworkSecurity.createIdentity(); // 정체된 시험 서버의 인증서
        String token = NetworkSecurity.newToken(); // 시험 서버 참가 비밀
        CountDownLatch release = new CountDownLatch(1); // 시험 서버의 미수신 상태 해제 신호
        AtomicReference<Throwable> failure = new AtomicReference<>(); // 시험 서버 실패 전달
        try (SSLServerSocket listener = (SSLServerSocket) identity.context().getServerSocketFactory()
                .createServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) { // loopback에서만 대기하는 시험 서버
            listener.setReceiveBufferSize(1024);
            Thread server = new Thread(() -> { // 인증 후 소켓을 읽지 않는 시험 상대
                try (SSLSocket socket = (SSLSocket) listener.accept()) { // 송신 정체를 만들 연결
                    socket.setReceiveBufferSize(1024);
                    socket.setSoTimeout(5000);
                    socket.startHandshake();
                    BoundedLineReader reader = new BoundedLineReader(socket); // 제한된 참가 인증 수신기
                    check(("AUTH|1|" + token).equals(reader.readLine(5000)), "stalled test auth");
                    socket.getOutputStream().write("AUTH_OK\n".getBytes(StandardCharsets.UTF_8));
                    socket.getOutputStream().flush();
                    release.await(10, TimeUnit.SECONDS);
                } catch (Throwable e) {
                    failure.set(e);
                }
            }, "StalledWriterServer");
            server.setDaemon(true);
            server.start();
            try (GameClient client = new GameClient("127.0.0.1", listener.getLocalPort(), // 종료 응답성을 확인할 실제 클라이언트
                    NetworkSecurity.joinCode(identity.fingerprint(), token), ignored -> { }, ignored -> { })) {
                client.connect();
                String frame = "x".repeat(GameProtocol.MAX_FRAME_BYTES); // 정상 크기의 최대 프레임
                int queued = 0; // 네트워크와 대기열에 보낸 프레임 수
                for (int i = 0; i < 1024; i++) { // 고정된 양까지만 송신 정체를 시도
                    if (!client.send(frame)) {
                        break;
                    }
                    queued++;
                    Thread.sleep(1);
                }
                check(queued > 0, "stalled writer received queued work");
                java.util.concurrent.FutureTask<Void> closing = new java.util.concurrent.FutureTask<>(client::close, null); // EDT 종료가 TLS 쓰기를 기다리지 않는지 검사
                SwingUtilities.invokeLater(closing);
                closing.get(2, TimeUnit.SECONDS);
                check(!client.isRunning(), "stalled connection cancelled");
            } finally {
                release.countDown();
            }
            server.join(3000);
            if (failure.get() != null) {
                throw new AssertionError("stalled server fixture failed", failure.get());
            }
        }
        pass("EDT disconnect returns while the TLS peer stops reading");
    }

    private static <T> T edt(Callable<T> action) throws Exception { // 모든 Swing 접근을 EDT에서 수행
        java.util.concurrent.FutureTask<T> task = new java.util.concurrent.FutureTask<>(action); // EDT 실행 결과 전달
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    private static Component find(Container parent, String name) { // 이름을 지정한 화면 요소 탐색
        for (Component component : parent.getComponents()) { // 현재 컨테이너의 자식 요소
            if (name.equals(component.getName())) {
                return component;
            }
            if (component instanceof Container container) {
                Component found = find(container, name); // 하위 컨테이너 탐색 결과
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JButton button(Container panel, String name) { // 시험할 버튼 조회
        return (JButton) find(panel, name);
    }

    private static JTextField field(Container panel, String name) { // 시험할 입력란 조회
        return (JTextField) find(panel, name);
    }

    private static String log(Container panel) { // 채팅 표시 내용 조회
        return ((JTextArea) find(panel, "chatLog")).getText();
    }

    private static void render(GameClientPanel panel, Path path) throws Exception { // 창을 띄우지 않고 실제 Swing 화면 렌더
        BufferedImage image = edt(() -> { // EDT에서 생성하는 화면 이미지
            panel.setSize(panel.getPreferredSize());
            layout(panel);
            BufferedImage result = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_RGB); // 렌더 대상
            Graphics2D graphics = result.createGraphics(); // 화면 그리기 문맥
            panel.printAll(graphics);
            graphics.dispose();
            return result;
        });
        ImageIO.write(image, "png", path.toFile());
    }

    private static void layout(Container parent) { // 화면을 표시하지 않고 하위 레이아웃 계산
        parent.doLayout();
        for (Component child : parent.getComponents()) { // 크기를 계산할 하위 요소
            if (child instanceof Container container) {
                layout(container);
            }
        }
    }

    private static void await(Callable<Boolean> condition, long timeoutMillis, String label) throws Exception { // 비동기 결과를 정해진 시간 내 확인
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis); // 검사 마감 시각
        while (System.nanoTime() < deadline) {
            if (condition.call()) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Timeout: " + label);
    }

    private static void check(boolean condition, String label) { // 실패 원인을 명시하는 단언
        if (!condition) {
            throw new AssertionError(label);
        }
    }

    private static void pass(String label) { // 검증 완료 항목 출력
        passed++;
        System.out.println("[PASS] " + label);
    }

    private static final class Fixture implements AutoCloseable { // 실제 서버와 시험 스레드의 수명을 함께 관리
        private final GameServer server; // 검사할 실제 게임 서버
        private final Thread thread; // 접속을 받는 서버 스레드
        private final AtomicReference<Throwable> failure = new AtomicReference<>(); // 비동기 서버 실패

        private Fixture(int capacity) throws Exception { // 임의의 로컬 포트로 서버 시작
            server = new GameServer("127.0.0.1", 0, capacity);
            thread = new Thread(() -> {
                try {
                    server.serve();
                } catch (Throwable e) {
                    failure.set(e);
                }
            }, "AcceptanceServer");
            thread.setDaemon(true);
            thread.start();
        }

        private Peer peer() throws Exception { // 참가 인증을 마친 시험 클라이언트 생성
            return new Peer(server.port(), server.joinCode(), true);
        }

        private Peer unauthenticated() throws Exception { // TLS만 연결한 시험 클라이언트 생성
            return new Peer(server.port(), server.joinCode(), false);
        }

        private void checkHealthy() { // 접속 담당 서버 스레드의 비정상 종료 검사
            check(failure.get() == null && thread.isAlive(), "server remains alive: " + failure.get());
        }

        @Override
        public void close() { // 시작한 서버와 스레드를 시험 종료 시 회수
            server.close();
            try {
                thread.join(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static final class Peer implements AutoCloseable { // 실제 TLS로 임의의 프로토콜 입력을 시험하는 참가자
        private final SSLSocket socket; // 암호화된 시험 연결
        private final BoundedLineReader reader; // 제한이 적용된 응답 수신기
        private final List<String> initial = new ArrayList<>(); // 초기 상태 스냅샷
        private String playerId; // 서버가 승인한 참가자 ID

        private Peer(int port, String code, boolean authenticate) throws Exception { // 서버 지문을 확인한 뒤 선택적으로 참가 인증
            NetworkSecurity.JoinCode join = NetworkSecurity.parseJoinCode(code); // 신뢰할 서버와 참가 비밀
            socket = (SSLSocket) NetworkSecurity.clientContext(join.fingerprint()).getSocketFactory()
                    .createSocket("127.0.0.1", port);
            socket.setSoTimeout(5000);
            socket.setEnabledProtocols(new String[] {"TLSv1.3"});
            socket.startHandshake();
            reader = new BoundedLineReader(socket);
            if (authenticate) {
                send("AUTH|1|" + join.token());
                check("AUTH_OK".equals(reader.readLine(5000)), "authentication accepted");
                while (true) {
                    String message = reader.readLine(5000); // 초기 상태의 다음 메시지
                    check(message != null, "ready before disconnect");
                    initial.add(message);
                    if (message.startsWith("WELCOME|")) {
                        playerId = message.substring(8);
                    }
                    if (message.equals("READY")) {
                        break;
                    }
                }
                check(playerId != null, "player ID assigned");
            }
        }

        private void send(String line) throws IOException { // 한 줄 메시지 전송
            raw((line + "\n").getBytes(StandardCharsets.UTF_8));
        }

        private void raw(byte[] bytes) throws IOException { // 경계값과 잘못된 입력을 직접 전송
            socket.getOutputStream().write(bytes);
            socket.getOutputStream().flush();
        }

        private void expect(String expected) throws Exception { // 기대하는 메시지가 제한 시간 안에 도착하는지 검사
            awaitMessage(expected, false);
        }

        private void expectPrefix(String prefix) throws Exception { // 오류 코드 종류에 독립적인 응답 검사
            awaitMessage(prefix, true);
        }

        private void awaitMessage(String expected, boolean prefix) throws Exception { // 다른 상태 방송을 건너뛰며 지정된 응답 확인
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5); // 응답 확인 마감
            while (System.nanoTime() < deadline) {
                String actual = reader.readLine(5000); // 서버의 다음 응답
                check(actual != null, "connection closed while waiting for " + expected);
                if (prefix ? actual.startsWith(expected) : actual.equals(expected)) {
                    return;
                }
            }
            throw new AssertionError("missing response: " + expected);
        }

        private void expectClosedWithoutState() throws Exception { // 미인증 연결에 게임 상태가 노출되지 않는지 확인
            waitClosed(true);
        }

        private void expectClosed() throws Exception { // 위반 연결이 제한 시간 안에 종료되는지 확인
            waitClosed(false);
        }

        private void waitClosed(boolean noState) throws Exception { // 남은 응답을 읽으며 종료와 상태 비공개 검사
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8); // 연결 정리 마감
            try {
                while (System.nanoTime() < deadline) {
                    String message = reader.readLine(8000); // 종료 전 남은 서버 응답
                    if (message == null) {
                        return;
                    }
                    if (noState) {
                        check(!message.startsWith("WELCOME") && !message.startsWith("STATE")
                                && !message.equals("READY"), "unauthenticated state leak");
                    }
                }
            } catch (java.net.SocketTimeoutException e) {
                throw new AssertionError("connection was not closed in time", e);
            } catch (IOException expected) {
                return;
            }
            throw new AssertionError("connection was not closed");
        }

        @Override
        public void close() throws IOException { // 해당 시험 연결만 종료
            socket.close();
        }
    }
}
