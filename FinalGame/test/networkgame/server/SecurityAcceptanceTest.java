package networkgame.server;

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

import networkgame.client.GameClient;
import networkgame.client.legacy.GameClientPanel;
import networkgame.game.legacy.PlayerState;
import networkgame.net.BoundedLineReader;
import networkgame.net.ConnectionSettings;
import networkgame.net.NetworkSecurity;
import networkgame.protocol.GameProtocol;
import networkgame.protocol.ProtocolTestSupport;

// 로컬 연결에서 서버 지문, 접속과 입력 제한, 잘못된 프레임에 대한 종료 동작을 확인한다.
public final class SecurityAcceptanceTest { // 실제 로컬 TLS 연결로 배포 전 보안과 게임 회귀를 검증
    private static int passed; // 완료한 검증 묶음 수

    private SecurityAcceptanceTest() { } // 테스트 유틸리티 생성 방지

    public static void main(String[] args) throws Exception { // 서버와 여러 클라이언트의 보안 수락 시험 실행
        Path artifacts = args.length == 0 // 로그와 Swing 렌더 결과 저장 위치
                ? Path.of("FinalGame", "build", "security-" + System.currentTimeMillis()) : Path.of(args[0]);
        Files.createDirectories(artifacts);
        System.setProperty("networkgame.dataDir", artifacts.resolve("data").toAbsolutePath().toString());
        persistentIdentity(artifacts);
        sharedValidation();
        gameLoopLifecycle();
        try (Fixture fixture = new Fixture(8)) { // 기본 localhost 서버와 시험 스레드
            protocolAndIsolation(fixture);
            tickMovement(fixture);
            authenticationDeadlines(fixture);
            guiClients(fixture, artifacts);
            fixture.checkHealthy();
        }
        capacityLimit();
        hostileServer();
        invalidWelcome();
        stalledWriterCancellation();
        Files.writeString(artifacts.resolve("result.txt"), "PASS: " + passed
                + " groups; TLS 1.3; loopback only; multiple clients; no firewall changes\n");
        System.out.println("ALL SECURITY ACCEPTANCE TESTS PASSED: " + passed);
        System.out.println("ARTIFACTS=" + artifacts.toAbsolutePath());
    }

    private static void persistentIdentity(Path root) throws Exception {
        Path first = root.resolve("identity-first");
        Path second = root.resolve("identity-second");
        String fingerprint;
        try (GameServer server = new GameServer("127.0.0.1", 0, 2, first)) {
            fingerprint = server.fingerprint();
            check(Files.isRegularFile(first.resolve("server.p12")), "first startup persists keystore");
        }
        try (GameServer restarted = new GameServer("127.0.0.1", 0, 2, first);
                GameServer other = new GameServer("0.0.0.0", 0, 2, second)) {
            check(fingerprint.equals(restarted.fingerprint()), "restart preserves fingerprint");
            check(!fingerprint.equals(other.fingerprint()), "different directory has different identity");
        }
        Files.writeString(first.resolve("server.p12"), "corrupt");
        try (GameServer broken = new GameServer("127.0.0.1", 0, 2, first)) {
            throw new AssertionError("corrupt identity rotated silently: " + broken.port());
        } catch (IOException | java.security.GeneralSecurityException expected) { }
        Files.delete(second.resolve("server.p12"));
        try {
            NetworkSecurity.createIdentity(second);
            throw new AssertionError("incomplete identity rotated silently");
        } catch (IOException expected) { }
        String old = System.getProperty("networkgame.fingerprint");
        try {
            System.setProperty("networkgame.fingerprint", fingerprint);
            check(ConnectionSettings.fingerprint().equals(fingerprint), "central fingerprint setting");
        } finally {
            if (old == null) { System.clearProperty("networkgame.fingerprint"); }
            else { System.setProperty("networkgame.fingerprint", old); }
        }
        pass("persistent identity: initial creation, stable restart, independent identity, corruption fails closed, wildcard bind");
    }

    private static void gameLoopLifecycle() throws Exception { // 느린 틱의 몰아 실행 방지와 정상·오류 종료 검증
        List<Long> starts = new ArrayList<>(); // 게임 Thread가 기록한 틱 시작 시각
        List<Long> finishes = new ArrayList<>(); // 게임 Thread가 기록한 틱 완료 시각
        CountDownLatch ticks = new CountDownLatch(4); // 관측할 실제 게임 루프 틱 수
        AtomicReference<Throwable> failure = new AtomicReference<>(); // 정상 루프의 예기치 않은 실패
        GameLoop loop = new GameLoop(() -> {
            starts.add(System.nanoTime());
            if (starts.size() == 1) {
                try {
                    Thread.sleep(140);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            finishes.add(System.nanoTime());
            ticks.countDown();
        }, () -> failure.set(new AssertionError("unexpected loop failure"))); // 첫 틱만 오래 걸리는 실제 루프
        try (loop) {
            loop.start();
            check(ticks.await(4, TimeUnit.SECONDS), "game loop runs without network input");
        }
        check(!loop.isRunning() && failure.get() == null, "normal loop stops and joins");
        for (int i = 1; i < starts.size(); i++) { // 지연 뒤에도 보장해야 할 최소 틱 간격
            check(starts.get(i) - (i == 1 ? finishes.get(i - 1) : starts.get(i - 1))
                    >= TimeUnit.MILLISECONDS.toNanos(GameProtocol.TICK_INTERVAL_MS - 2),
                    "stalled tick is not followed by catch-up bursts");
        }
        CountDownLatch failed = new CountDownLatch(1); // 갱신 예외가 종료 처리로 전달됐는지 확인
        GameLoop failingLoop = new GameLoop(() -> { throw new IllegalStateException("expected test failure"); },
                failed::countDown); // 상태 갱신 오류가 발생하는 시험 루프
        try (failingLoop) {
            failingLoop.start();
            check(failed.await(3, TimeUnit.SECONDS), "loop failure is reported");
        }
        check(!failingLoop.isRunning(), "failed loop terminates");
        pass("game loop ticks independently, skips catch-up, and stops on close or failure");
    }

    private static void tickMovement(Fixture fixture) throws Exception { // 실제 TLS 요청으로 틱 이동과 연결별 목표 수명 검증
        try (Peer a = fixture.peer(); Peer b = fixture.peer()) { // 같은 상태 변경을 관측할 두 참가자
            PlayerState before = a.initialState(); // 서버가 배정한 첫 위치
            PlayerState target = new PlayerState(a.playerId, before.x() + 160, before.y() + 100); // 여러 틱이 필요한 대각선 목표
            long sentAt = System.nanoTime(); // 반복 요청을 보내기 직전 시각
            a.raw(("MOVE|" + a.playerId + "|" + target.x() + "|" + target.y() + "\n").repeat(20)
                    .getBytes(StandardCharsets.UTF_8));
            List<PlayerState> received = new ArrayList<>(); // 첫 참가자가 관측한 모든 중간 좌표
            PlayerState previous = before; // 직전 틱에서 확정된 좌표
            do {
                PlayerState current = a.nextState(a.playerId); // 다음 틱의 서버 확정 위치
                double distance = Math.hypot(current.x() - previous.x(), current.y() - previous.y()); // 실제 틱 사이 이동 거리
                check(distance > 0 && distance <= GameProtocol.MAX_MOVE_PER_TICK,
                        "diagonal movement stays within per-tick speed");
                check(current.x() >= previous.x() && current.x() <= target.x()
                        && current.y() >= previous.y() && current.y() <= target.y(), "no target overshoot");
                received.add(current);
                previous = current;
                check(received.size() <= 30, "bounded ticks to target");
            } while (!previous.equals(target));
            check(received.size() > 1, "long target does not teleport");
            check(System.nanoTime() - sentAt >= TimeUnit.MILLISECONDS.toNanos(
                    (received.size() - 1L) * GameProtocol.TICK_INTERVAL_MS - 20),
                    "repeated requests cannot multiply movement speed");
            for (PlayerState expected : received) { // 두 연결에 같은 순서로 전달된 중간 상태
                check(expected.equals(b.nextState(a.playerId)), "both clients observe identical tick states");
            }
            a.expectNoState(a.playerId, 180);
            PlayerState replacement = new PlayerState(a.playerId, target.x() - 32, target.y()); // 마지막 요청이 덮어쓸 가까운 새 목표
            a.raw(("MOVE|" + a.playerId + "|692|392\nMOVE|" + a.playerId + "|"
                    + replacement.x() + "|" + replacement.y() + "\n").getBytes(StandardCharsets.UTF_8));
            a.expect(replacement.message());
            b.expect(replacement.message());
            a.expectNoState(a.playerId, 180);
            pass("tick movement: speed cap, diagonal distance, identical broadcasts, latest target and stop");

            a.send("MOVE|" + a.playerId + "|692|392");
            a.nextState(a.playerId);
            a.send("bye");
            a.expect("BYE");
            b.expect("LEFT|" + a.playerId);
            b.expectNoState(a.playerId, 180);
            try (Peer rejoined = fixture.peer()) { // 퇴장한 연결의 이동 목표가 재접속에 남지 않는지 확인
                check(!rejoined.playerId.equals(a.playerId), "reconnect receives a new identity");
                check(rejoined.initial.stream().noneMatch(line -> line.startsWith("STATE|" + a.playerId + "|")),
                        "left player is absent from later snapshot");
                rejoined.expectNoState(rejoined.playerId, 180);
            }
            assertPeerHealthy(b);
            pass("moving disconnect: no state after LEFT, fresh reconnect, other client remains usable");
        }
    }

    private static void sharedValidation() throws Exception { // 참가 코드와 프레임 제한의 경계 조건 검사
        check(NetworkSecurity.validFrame("한글 | hello 😀"), "valid Unicode frame");
        check(!NetworkSecurity.validFrame("a\nb"), "newline injection rejected");
        check(!NetworkSecurity.validFrame("a\u0000b"), "control character rejected");
        check(!NetworkSecurity.validFrame("\ud800"), "broken surrogate rejected");
        check(NetworkSecurity.validFrame("x".repeat(4096)), "exact byte limit");
        check(!NetworkSecurity.validFrame("가".repeat(1366)), "UTF-8 byte limit");
        try {
            NetworkSecurity.clientContext("missing");
            throw new AssertionError("missing fingerprint accepted");
        } catch (IllegalArgumentException expected) {
            check(!expected.getMessage().contains("missing"), "secret not echoed");
        }
        RateLimiter limiter = new RateLimiter(2, 1); // 순간 요청 제한 검증기
        check(limiter.allow() && limiter.allow() && !limiter.allow(), "burst limit");
        for (String invalid : List.of("8.8.8.8", "localhost", "::")) { // 외부 전체 노출이나 임의 DNS 바인딩 시도
            try (GameServer ignored = new GameServer(invalid, 0, 8)) { // 생성 자체가 거절되어야 하는 서버
                throw new AssertionError("invalid bind accepted: " + invalid + ":" + ignored.port());
            } catch (IllegalArgumentException | IOException expected) {
                // 유효하지 않은 접속 범위는 서버를 열기 전에 거절한다.
            }
        }
        pass("frame boundaries, fingerprint validation, rate limit, unsafe bind rejected");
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

            String fingerprint = fixture.server.fingerprint();
            for (String request : List.of("HELLO|4", "HELLO|999", "HELLO|" + GameProtocol.VERSION + "|extra",
                    "AUTH|3|old-token|old-device", "MOVE|P1|10|10", "HELLO|" + GameProtocol.VERSION + "\u0000")) {
                try (Peer outsider = fixture.unauthenticated()) {
                    outsider.send(request);
                    outsider.expectClosedWithoutState();
                }
            }
            String badFingerprint = (fingerprint.charAt(0) == '0' ? "1" : "0") // 서버 지문 한 글자를 바꾼 코드
                    + fingerprint.substring(1);
            try (GameClient outsider = new GameClient("127.0.0.1", fixture.server.port(), // 지문이 다른 서버에는 토큰도 보내지 않는 클라이언트
                    badFingerprint, ignored -> { }, ignored -> { })) {
                try {
                    outsider.connect();
                    throw new AssertionError("wrong certificate accepted");
                } catch (IOException expected) {
                    check(expected instanceof javax.net.ssl.SSLHandshakeException,
                            "wrong fingerprint is rejected during TLS, before HELLO");
                    check(!outsider.isRunning(), "failed pin leaves no live connection");
                }
            }
            assertPeerHealthy(a);
            pass("old authentication, protocol version, malformed HELLO, pre-HELLO commands and wrong certificate denied");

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
            partial.raw(("HELLO|" + GameProtocol.VERSION).getBytes(StandardCharsets.UTF_8));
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
        GameClientPanel a = edt(() -> new GameClientPanel("127.0.0.1", fixture.server.port(), fixture.server.fingerprint())); // 첫 번째 화면
        GameClientPanel b = edt(() -> new GameClientPanel("127.0.0.1", fixture.server.port(), fixture.server.fingerprint())); // 두 번째 화면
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
                a.getActionMap().get("hold-D").actionPerformed(new ActionEvent(a, 0, "hold-D"));
                a.getActionMap().get("release-D").actionPerformed(new ActionEvent(a, 0, "release-D"));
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
        AtomicReference<Throwable> failure = new AtomicReference<>(); // 시험 서버 내부 실패 전달
        CountDownLatch closed = new CountDownLatch(1); // 클라이언트 종료 감지
        try (SSLServerSocket listener = (SSLServerSocket) identity.context().getServerSocketFactory()
                .createServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) { // 시험 PC에만 열리는 악성 응답 서버
            Thread sender = new Thread(() -> { // 지나치게 긴 메시지를 보내는 제어 가능한 서버
                try (SSLSocket socket = (SSLSocket) listener.accept()) { // 시험 대상 클라이언트 연결
                    socket.setSoTimeout(5000);
                    socket.startHandshake();
                    BoundedLineReader reader = new BoundedLineReader(socket); // 참가 요청을 제한해서 읽는 수신기
                    ProtocolTestSupport.server(socket, reader);
                    OutputStream output = socket.getOutputStream(); // 시험용 서버 송신 스트림
                    output.write(("WELCOME|" + GameProtocol.VERSION + "|P1\n").getBytes(StandardCharsets.UTF_8));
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
                    identity.fingerprint(), ignored -> { }, ignored -> closed.countDown())) {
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

    private static void invalidWelcome() throws Exception {
        NetworkSecurity.Identity identity = NetworkSecurity.createIdentity();
        for (String response : List.of("WELCOME|999|P1", "WELCOME|" + GameProtocol.VERSION,
                "WELCOME|" + GameProtocol.VERSION + "|invalid", "READY")) {
            AtomicReference<Throwable> failure = new AtomicReference<>();
            try (SSLServerSocket listener = (SSLServerSocket) identity.context().getServerSocketFactory()
                    .createServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
                listener.setSoTimeout(5000);
                Thread server = new Thread(() -> {
                    try (SSLSocket socket = (SSLSocket) listener.accept()) {
                        socket.setSoTimeout(5000);
                        socket.setEnabledProtocols(new String[] {"TLSv1.3"});
                        socket.startHandshake();
                        ProtocolTestSupport.server(socket, new BoundedLineReader(socket));
                        socket.getOutputStream().write((response + "\n").getBytes(StandardCharsets.UTF_8));
                        socket.getOutputStream().flush();
                    } catch (Throwable e) { failure.set(e); }
                }, "InvalidWelcomeServer");
                server.start();
                try (GameClient client = new GameClient("127.0.0.1", listener.getLocalPort(),
                        identity.fingerprint(), ignored -> { }, ignored -> { })) {
                    try {
                        client.connect();
                        throw new AssertionError("invalid WELCOME accepted: " + response);
                    } catch (IOException expected) { check(!client.isRunning(), "invalid WELCOME disconnected"); }
                }
                server.join(6000);
                check(!server.isAlive() && failure.get() == null, "invalid WELCOME fixture: " + failure.get());
            }
        }
        pass("client rejects incompatible version, missing fields and malformed WELCOME before entering session");
    }

    private static void assertPeerHealthy(Peer peer) throws Exception { // 다른 연결의 위반 이후 정상 통신 확인
        peer.send("PING");
        peer.expect("PONG");
    }

    private static void stalledWriterCancellation() throws Exception { // 상대가 읽지 않아도 GUI에서 연결 종료가 반환되는지 검증
        NetworkSecurity.Identity identity = NetworkSecurity.createIdentity(); // 정체된 시험 서버의 인증서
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
                    ProtocolTestSupport.server(socket, reader);
                    socket.getOutputStream().write(("WELCOME|" + GameProtocol.VERSION + "|P1\n").getBytes(StandardCharsets.UTF_8));
                    socket.getOutputStream().flush();
                    release.await(10, TimeUnit.SECONDS);
                } catch (Throwable e) {
                    failure.set(e);
                }
            }, "StalledWriterServer");
            server.setDaemon(true);
            server.start();
            try (GameClient client = new GameClient("127.0.0.1", listener.getLocalPort(), // 종료 응답성을 확인할 실제 클라이언트
                    identity.fingerprint(), ignored -> { }, ignored -> { })) {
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
            return new Peer(server.port(), server.fingerprint(), true);
        }

        private Peer unauthenticated() throws Exception { // TLS만 연결한 시험 클라이언트 생성
            return new Peer(server.port(), server.fingerprint(), false);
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
            socket = (SSLSocket) NetworkSecurity.clientContext(code).getSocketFactory()
                    .createSocket("127.0.0.1", port);
            socket.setSoTimeout(5000);
            socket.setEnabledProtocols(new String[] {"TLSv1.3"});
            socket.startHandshake();
            reader = new BoundedLineReader(socket);
            if (authenticate) {
                send("HELLO|" + GameProtocol.VERSION);
                while (true) {
                    String message = reader.readLine(5000); // 초기 상태의 다음 메시지
                    check(message != null, "ready before disconnect");
                    initial.add(message);
                    if (message.startsWith("WELCOME|")) {
                        playerId = message.split("\\|", -1)[2];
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

        private PlayerState initialState() { // 초기 스냅샷에서 자신의 좌표 반환
            String line = initial.stream().filter(value -> value.startsWith("STATE|" + playerId + "|"))
                    .findFirst().orElseThrow(); // 최초 접속 시 받은 내 상태 메시지
            return parseState(line);
        }

        private PlayerState nextState(String id) throws Exception { // 다른 알림을 건너뛰며 지정 플레이어의 다음 상태 수신
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5); // 상태 수신 기한
            while (System.nanoTime() < deadline) {
                String line = reader.readLine(5000); // 서버에서 받은 다음 프레임
                check(line != null, "connection remains open while waiting for state");
                if (line.startsWith("STATE|" + id + "|")) {
                    return parseState(line);
                }
            }
            throw new AssertionError("missing state for " + id);
        }

        private static PlayerState parseState(String line) { // 수신 상태를 비교 가능한 불변 값으로 변환
            String[] fields = line.split("\\|", -1); // 명령·ID·좌표 필드
            check(fields.length == 4 && fields[0].equals("STATE"), "well-formed state");
            return new PlayerState(fields[1], Integer.parseInt(fields[2]), Integer.parseInt(fields[3]));
        }

        private void expectNoState(String id, int milliseconds) throws Exception { // 정지·퇴장 후 불필요한 상태가 계속 생성되는지 검사
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(milliseconds); // 상태가 없어야 할 관측 구간
            while (System.nanoTime() < deadline) {
                int remaining = (int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())); // 남은 수신 대기 시간
                try {
                    String line = reader.readLine(remaining); // 관측 구간의 다음 서버 메시지
                    check(line != null, "connection stays open while player is stationary");
                    check(!line.startsWith("STATE|" + id + "|"), "no stale or stationary state broadcast");
                } catch (java.net.SocketTimeoutException expected) {
                    return;
                }
            }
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
