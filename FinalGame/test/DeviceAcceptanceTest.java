import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.SSLSocket;

public final class DeviceAcceptanceTest { // 실제 TLS에서 승인·서명·해제·다중 창 경계를 검증
    private static final List<String> results = new ArrayList<>(); // 검증 결과 기록
    private DeviceAcceptanceTest() { } // 테스트 도우미 생성 방지

    public static void main(String[] args) throws Exception { // 사용자 저장소와 분리한 수용 시험
        Path root = Path.of(args[0]).toAbsolutePath(); // 이번 실행의 저장 위치
        Files.createDirectories(root);
        DeviceIdentity a = DeviceIdentity.load(root.resolve("client-a")); // 등록할 첫 기기
        DeviceIdentity b = DeviceIdentity.load(root.resolve("client-b")); // 다른 기기
        DeviceIdentity stranger = DeviceIdentity.load(root.resolve("stranger")); // 미등록 기기
        check(a.id().equals(DeviceIdentity.load(root.resolve("client-a")).id()), "persistent identity");
        check(!a.id().equals(b.id()), "distinct identity");
        Path exported = root.resolve("client-a.ngdevice"); // 공개 파일
        a.registration("노트북 A").export(exported);
        check(DeviceRegistration.read(exported).id().equals(a.id()), "public export round trip");
        String secret = Files.readString(root.resolve("client-a/identity.key")).strip().split("\n")[2]; // 유출 여부를 비교할 비밀키 문자열
        check(!Files.readString(exported).contains(secret), "export contains no private key");
        reject(() -> a.registration("A").export(exported), "export never overwrites");
        reject(() -> DeviceRegistration.parse("NGDEVICE1|QQ|not-a-key"), "invalid public key");
        Path corrupt = root.resolve("corrupt-client"); // 손상된 기기 키 시험
        DeviceIdentity.load(corrupt);
        Files.writeString(corrupt.resolve("identity.key"), "corrupt");
        reject(() -> DeviceIdentity.load(corrupt), "corrupt identity fails closed");
        check(Files.readString(corrupt.resolve("identity.key")).equals("corrupt"), "no silent key replacement");
        pass("persistent unique identity, public-only export, overwrite and corrupt-key protection");

        Path registry = root.resolve("server"); // 재시작 후에도 유지할 승인 목록
        try (Fixture fixture = new Fixture(registry)) {
            deny(fixture, a, "등록되지 않은 기기");
            fixture.approve(DeviceRegistration.read(exported));
            fixture.approve(b.registration("PC B"));
            reject(() -> { try (DeviceRegistry duplicate = new DeviceRegistry(registry)) { duplicate.list(); } }, "registry single writer");
            deny(fixture, stranger, "등록되지 않은 기기");
            pass("empty registry and unregistered device denied despite correct join code; registry writer lock");

            try (Raw raw = new Raw(fixture)) {
                raw.send("AUTH|3|" + "A".repeat(32) + "|" + a.id());
                check("ERROR|AUTH_FAILED".equals(raw.read()), "join code still mandatory");
            }
            try (Raw raw = new Raw(fixture)) {
                raw.send("AUTH|2|" + raw.code.token());
                check("ERROR|AUTH_FAILED".equals(raw.read()), "old protocol denied");
            }
            try (Raw raw = new Raw(fixture)) {
                String nonce = raw.challenge(a.id()); // 다른 키로 승인 기기를 사칭할 확인값
                raw.send("PROOF|" + stranger.sign(raw.payload(a.id(), nonce)));
                raw.denied();
            }
            String oldProof; // 연결 간 재사용을 시도할 서명
            try (Raw raw = new Raw(fixture)) {
                oldProof = a.sign(raw.payload(a.id(), raw.challenge(a.id())));
                raw.send("PROOF|" + oldProof);
                check("AUTH_OK".equals(raw.read()), "valid raw proof accepted");
            }
            try (Raw raw = new Raw(fixture)) {
                raw.challenge(a.id()); raw.send("PROOF|" + oldProof); raw.denied();
            }
            try (Raw raw = new Raw(fixture)) {
                String nonce = raw.challenge(a.id()); // 잘못된 서버 문맥으로 만든 서명 검사
                raw.send("PROOF|" + a.sign(DeviceAuthentication.challenge("0".repeat(64), raw.code.token(), a.id(), nonce)));
                raw.denied();
            }
            pass("join code and version enforced; forged device, replay and wrong-server signatures denied");

            try (Peer one = new Peer(fixture, a); Peer two = new Peer(fixture, a); Peer other = new Peer(fixture, b)) {
                check(!one.id.equals(two.id), "one device supports separate player IDs");
                one.client.send("CHAT|같은 PC 두 창");
                two.expect("같은 PC 두 창");
                one.client.send("CHAT|first-health"); one.expect("first-health");
                try (Raw stalled = new Raw(fixture)) {
                    stalled.challenge(a.id());
                    long began = System.nanoTime(); // 무응답 인증의 전체 제한 시간 측정
                    stalled.closedWithoutGame();
                    check(System.nanoTime() - began < TimeUnit.SECONDS.toNanos(7), "proof timeout bounded");
                }
                other.client.send("CHAT|other-health"); other.expect("other-health");
                fixture.revoke(a.id());
                check(one.closed.await(3, TimeUnit.SECONDS) && two.closed.await(3, TimeUnit.SECONDS), "revoke closes every session of device");
                other.client.send("CHAT|other-health"); other.expect("other-health");
                deny(fixture, a, "등록되지 않은 기기");
                pass("same-device two clients, chat, proof timeout isolation, revoke disconnects both while other device survives");
            }
            fixture.approve(a.registration("A 재승인"));
            try (Raw pending = new Raw(fixture)) {
                String nonce = pending.challenge(a.id()); // 서명을 만드는 동안 해제되는 연결
                fixture.revoke(a.id());
                try { pending.send("PROOF|" + a.sign(pending.payload(a.id(), nonce))); } catch (IOException expected) { }
                pending.closedWithoutGame();
            }
            pass("revocation during challenge denies admission and emits no game state");
        }
        try (Fixture restarted = new Fixture(registry)) {
            deny(restarted, a, "등록되지 않은 기기");
            try (Peer stillApproved = new Peer(restarted, b)) { stillApproved.client.send("CHAT|restart-health"); stillApproved.expect("restart-health"); }
            restarted.approve(a.registration("다시 등록한 A"));
            try (Peer approvedAgain = new Peer(restarted, a)) { check(approvedAgain.id != null, "reapproved device admitted"); }
            pass("approvals and revocations survive server restart; explicit reapproval restores access");
        }
        Files.writeString(registry.resolve("devices.txt"), "broken");
        reject(() -> { try (DeviceRegistry broken = new DeviceRegistry(registry)) { broken.list(); } }, "corrupt registry fails closed");
        pass("corrupt registry never becomes an empty permissive registry");
        Files.write(root.resolve("device-result.txt"), results, StandardCharsets.UTF_8);
        System.out.println("ALL DEVICE TESTS PASSED: " + results.size() + "\nARTIFACTS=" + root);
    }

    private static void deny(Fixture fixture, DeviceIdentity identity, String message) throws Exception { // 거부된 연결에는 초기 게임 상태도 전달되지 않는지 확인
        BlockingQueue<String> messages = new LinkedBlockingQueue<>(); // 인증 전 수신한 게임 메시지
        try (GameClient client = new GameClient("127.0.0.1", fixture.server.port(), fixture.server.joinCode(), identity, messages::add, ignored -> { })) {
            try { client.connect(); throw new AssertionError("unregistered accepted"); }
            catch (IOException expected) { check(expected.getMessage().contains(message), "actionable denial reason"); }
            check(messages.isEmpty(), "no game state before authentication");
        }
    }

    private static final class Fixture implements AutoCloseable { // 실제 loopback 서버 수명과 실패 수집
        private final GameServer server; // 시험 대상 서버
        private final Thread thread; // accept 루프
        private final AtomicReference<Throwable> failure = new AtomicReference<>(); // 비정상 서버 종료 기록
        private Fixture(Path registry) throws Exception {
            server = new GameServer("127.0.0.1", 0, 16, registry);
            thread = new Thread(() -> { try { server.serve(); } catch (Throwable e) { failure.set(e); } }, "DeviceTestServer");
            thread.start();
        }
        private void approve(DeviceRegistration device) throws IOException { // 운영과 같은 전체 목록 교체 경로로 시험 기기 승인
            List<DeviceRegistration> approved = new ArrayList<>(server.registeredDevices()); // 다른 기기의 승인을 유지할 사본
            approved.removeIf(existing -> existing.id().equals(device.id()));
            approved.add(device);
            server.replaceRegisteredDevices(approved);
        }
        private void revoke(String id) throws IOException { // 전체 목록에서 시험 키를 제외해 실제 해제 경로 검증
            server.replaceRegisteredDevices(server.registeredDevices().stream()
                    .filter(device -> !device.id().equals(id)).toList());
        }
        @Override public void close() throws IOException { // 서버 종료와 비정상 실패 검사
            server.close();
            try { thread.join(3000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException(e); }
            check(!thread.isAlive() && failure.get() == null, "healthy server shutdown");
        }
    }

    private static final class Peer implements AutoCloseable { // 정상 클라이언트의 참가·통신·종료 관측
        private final BlockingQueue<String> messages = new LinkedBlockingQueue<>(); // 수신 메시지
        private final CountDownLatch closed = new CountDownLatch(1); // 종료 콜백
        private final GameClient client; // 실제 클라이언트 구현
        private final String id; // 별도로 배정된 플레이어 식별자
        private Peer(Fixture fixture, DeviceIdentity identity) throws Exception {
            client = new GameClient("127.0.0.1", fixture.server.port(), fixture.server.joinCode(), identity, messages::add, ignored -> closed.countDown());
            client.connect(); id = expect("WELCOME|").substring(8); expect("READY");
        }
        private String expect(String fragment) throws Exception { // 제한 시간 내 원하는 응답 대기
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < deadline) {
                String line = messages.poll(100, TimeUnit.MILLISECONDS);
                if (line != null && line.contains(fragment)) { return line; }
            }
            throw new AssertionError("missing " + fragment);
        }
        @Override public void close() { client.close(); } // 시험 연결 반환
    }

    private static final class Raw implements AutoCloseable { // 변조·재전송·지연 인증을 보내는 제한된 TLS 시험 연결
        private final SSLSocket socket; // 서버 인증서를 검증한 연결
        private final BoundedLineReader reader; // 제한된 수신기
        private final BufferedWriter writer; // 인증 프레임 출력
        private final NetworkSecurity.JoinCode code; // 현재 서버의 인증 문맥
        private Raw(Fixture fixture) throws Exception {
            code = NetworkSecurity.parseJoinCode(fixture.server.joinCode());
            socket = (SSLSocket) NetworkSecurity.clientContext(code.fingerprint()).getSocketFactory().createSocket("127.0.0.1", fixture.server.port());
            socket.setEnabledProtocols(new String[] {"TLSv1.3"}); socket.setSoTimeout(7000); socket.startHandshake();
            reader = new BoundedLineReader(socket);
            writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
        }
        private void send(String line) throws IOException { writer.write(line + "\n"); writer.flush(); } // 인증 요청 전송
        private String read() throws IOException { return reader.readLine(7000); } // 응답 한 줄
        private String challenge(String id) throws IOException { // 승인 기기에 대한 확인값 요청
            send("AUTH|3|" + code.token() + "|" + id);
            String line = read();
            check(line != null && line.startsWith("CHALLENGE|"), "challenge issued"); return line.substring(10);
        }
        private byte[] payload(String id, String nonce) { return DeviceAuthentication.challenge(code.fingerprint(), code.token(), id, nonce); } // 서명 문맥
        private void denied() throws IOException { // 잘못된 서명 거부와 상태 비노출
            String line = read();
            check(line == null || line.equals("ERROR|DEVICE_AUTH_FAILED"), "invalid signature denied before state");
        }
        private void closedWithoutGame() throws IOException { // EOF 또는 소켓 강제 종료만 허용
            try { check(read() == null, "no game state after revoke/timeout"); }
            catch (java.net.SocketTimeoutException e) { throw new AssertionError("server failed to close", e); }
            catch (java.net.SocketException | javax.net.ssl.SSLException expected) { }
        }
        @Override public void close() throws IOException { socket.close(); } // 시험 소켓 반환
    }

    @FunctionalInterface private interface Action { void run() throws Exception; } // 실패를 기대하는 시험 작업
    private static void reject(Action action, String label) throws Exception { // 명시적 예외가 발생하는지 확인
        try { action.run(); } catch (IOException | IllegalArgumentException expected) { return; }
        throw new AssertionError(label);
    }
    private static void check(boolean value, String label) { if (!value) { throw new AssertionError(label); } } // 검증 실패 중단
    private static void pass(String label) { results.add("PASS: " + label); System.out.println("[PASS] " + label); } // 완료 결과 기록
}
