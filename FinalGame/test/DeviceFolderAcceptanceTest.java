import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

public final class DeviceFolderAcceptanceTest { // 폴더만으로 승인·해제하는 실제 로컬 TLS 수용 시험
    private static final List<String> results = new ArrayList<>(); // 완료한 검증 기록
    private DeviceFolderAcceptanceTest() { } // 테스트 객체 생성 방지

    public static void main(String[] args) throws Exception { // 실제 사용자 데이터와 분리된 파일·소켓 검사
        Path root = Path.of(args[0]).resolve("folder-tests").toAbsolutePath(); // 이번 실행 전용 데이터
        Files.createDirectories(root);
        DeviceIdentity a = DeviceIdentity.load(root.resolve("client-a")); // 같은 PC의 두 창에서 공유할 키
        DeviceIdentity b = DeviceIdentity.load(root.resolve("client-b")); // 다른 승인 기기
        DeviceIdentity old = DeviceIdentity.load(root.resolve("old-client")); // 예전 승인 캐시에만 있던 기기
        Path approvals = root.resolve("approved-devices"); // 유일한 승인 기준 폴더
        Files.createDirectories(approvals.resolve("nested"));
        Path fileA = approvals.resolve("노트북 A.ngdevice"); // 공백·한글 이름의 정상 등록 파일
        a.registration("노트북 A").export(fileA);
        b.registration("B").export(approvals.resolve("ignored.txt"));
        b.registration("B").export(approvals.resolve("nested/ignored.ngdevice"));
        Files.writeString(approvals.resolve("broken.ngdevice"), "incomplete");
        Files.writeString(approvals.resolve("oversized.ngdevice"), "x".repeat(1025));
        Path registry = root.resolve("server-cache"); // 기존 캐시를 고의로 남길 위치
        try (DeviceRegistry previous = new DeviceRegistry(registry)) { previous.replace(List.of(old.registration("이전 승인"))); }
        try (Fixture fixture = new Fixture(registry, approvals)) {
            check(fixture.server.registeredDevices().size() == 1 && approved(fixture, a), "startup snapshot uses folder only");
            deny(fixture, old); deny(fixture, b);
            pass("startup folder scan replaces old approvals; invalid, oversized, wrong-extension and nested files excluded");
            try (Peer one = new Peer(fixture, a); Peer two = new Peer(fixture, a)) {
                check(!one.id.equals(two.id), "same device has two independent players");
                one.chat("folder-two-clients"); two.expect("folder-two-clients");
                Path fileB = approvals.resolve("PC B.NGDEVICE"); // 대문자 확장자도 허용하는 공개 파일
                b.registration("PC B").export(fileB);
                await(() -> approved(fixture, b), "automatic live addition");
                try (Peer other = new Peer(fixture, b)) {
                    pass("same-PC multiple clients retained; live file addition automatically admits another device");
                    Files.writeString(fileA, b.registration("B 복사본").encode());
                    await(() -> !approved(fixture, a), "replacement revokes old key");
                    check(one.closed.await(3, TimeUnit.SECONDS) && two.closed.await(3, TimeUnit.SECONDS), "both old-key sessions disconnected");
                    deny(fixture, a);
                    other.chat("other-device-survives"); other.expect("other-device-survives");
                    Files.delete(fileB);
                    fixture.folder.refresh();
                    check(approved(fixture, b), "duplicate key remains approved until last file removed");
                    Files.delete(fileA);
                    await(() -> !approved(fixture, b), "last registration file removed");
                    check(other.closed.await(3, TimeUnit.SECONDS), "last file deletion disconnects client");
                    deny(fixture, b);
                    pass("file replacement and deletion revoke all matching sessions; duplicate public keys and other device isolation handled");
                }
            }
            a.registration("A 재등록").export(fileA);
            await(() -> approved(fixture, a), "live reapproval");
            try (Peer restored = new Peer(fixture, a)) {
                Files.writeString(fileA, "bad file");
                await(() -> !approved(fixture, a), "corrupt file revokes previous approval");
                check(restored.closed.await(3, TimeUnit.SECONDS), "corrupt replacement disconnects old session");
                deny(fixture, a);
            }
            Files.writeString(fileA, a.registration("A 복구").encode());
            await(() -> approved(fixture, a), "repaired file approved automatically");
            try (Peer restored = new Peer(fixture, a)) {
                Path moved = root.resolve("approved-offline"); // 폴더 전체를 빼는 경우의 접근 실패 재현
                Files.move(approvals, moved);
                await(() -> fixture.server.registeredDevices().isEmpty(), "missing folder clears approvals");
                check(restored.closed.await(3, TimeUnit.SECONDS), "missing folder disconnects existing client");
                Files.move(moved, approvals);
                await(() -> approved(fixture, a), "restored folder reloads");
            }
            pass("corrupt file and missing folder fail closed; restoring valid files automatically recovers approval");

            for (int i = 0; i < 257; i++) { Files.writeString(approvals.resolve("extra-" + i + ".txt"), ""); }
            fixture.folder.refresh();
            check(fixture.server.registeredDevices().isEmpty(), "bounded scan rejects oversized directory");
            for (int i = 0; i < 257; i++) { Files.delete(approvals.resolve("extra-" + i + ".txt")); }
            fixture.folder.refresh(); check(approved(fixture, a), "bounded scan recovers");
            pass("directory scan is bounded and recovers after excess files are removed");
        }
        Files.delete(fileA);
        try (Fixture restarted = new Fixture(registry, approvals)) {
            check(restarted.server.registeredDevices().isEmpty(), "deleted-while-stopped file cannot survive in cache");
            deny(restarted, a);
            b.registration("B 새 승인").export(approvals.resolve("b.ngdevice"));
            await(() -> approved(restarted, b), "restart live approval");
            try (Peer current = new Peer(restarted, b)) { current.chat("restart-folder"); current.expect("restart-folder"); }
        }
        pass("restart rebuilds approvals from files and never revives removed cached keys");
        Files.write(root.resolve("folder-result.txt"), results);
        System.out.println("ALL FOLDER TESTS PASSED: " + results.size() + "\nARTIFACTS=" + root);
    }

    private static boolean approved(Fixture fixture, DeviceIdentity identity) { return fixture.server.registeredDevice(identity.id()) != null; } // 승인 반영 관측
    private static void await(BooleanSupplier condition, String label) throws Exception { // 실제 1초 주기 갱신의 제한된 대기
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5); // 최대 대기 시한
        while (System.nanoTime() < deadline) { if (condition.getAsBoolean()) { return; } Thread.sleep(25); }
        throw new AssertionError(label);
    }
    private static void deny(Fixture fixture, DeviceIdentity identity) throws Exception { // 정상 코드가 있어도 미등록 키는 게임 상태를 받지 못함
        BlockingQueue<String> received = new LinkedBlockingQueue<>(); // 거부 전 상태 노출 감시
        try (GameClient client = new GameClient("127.0.0.1", fixture.server.port(), fixture.server.joinCode(), identity, received::add, ignored -> { })) {
            try { client.connect(); throw new AssertionError("unregistered accepted"); }
            catch (IOException expected) { check(expected.getMessage().contains("등록되지 않은 기기"), "device rejection"); }
            check(received.isEmpty(), "no game state leaked");
        }
    }

    private static final class Fixture implements AutoCloseable { // 서버와 폴더 감시 수명
        private final GameServer server; // 시험 대상 서버
        private final DeviceFolder folder; // 실제 주기적 파일 검사
        private final Thread thread; // accept 루프
        private final AtomicReference<Throwable> failure = new AtomicReference<>(); // 비정상 종료 감시
        private Fixture(Path registry, Path approvals) throws Exception {
            server = new GameServer("127.0.0.1", 0, 16, registry);
            folder = new DeviceFolder(server, approvals);
            thread = new Thread(() -> { try { server.serve(); } catch (Throwable e) { failure.set(e); } }, "FolderTestServer");
            thread.start();
        }
        @Override public void close() throws IOException { // 만든 감시자·서버·Thread 정리
            folder.close(); server.close();
            try { thread.join(3000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException(e); }
            check(!thread.isAlive() && failure.get() == null, "healthy shutdown");
        }
    }
    private static final class Peer implements AutoCloseable { // 정상 기기 접속과 종료 알림 관측
        private final BlockingQueue<String> messages = new LinkedBlockingQueue<>(); // 수신 메시지
        private final CountDownLatch closed = new CountDownLatch(1); // 접속 종료 알림
        private final GameClient client; // 실제 클라이언트
        private final String id; // 연결별 플레이어 ID
        private Peer(Fixture fixture, DeviceIdentity identity) throws Exception {
            client = new GameClient("127.0.0.1", fixture.server.port(), fixture.server.joinCode(), identity, messages::add, ignored -> closed.countDown());
            client.connect(); id = expect("WELCOME|").substring(8); expect("READY");
        }
        private String expect(String fragment) throws Exception { // 제한 시간 안에 정상 메시지 확인
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5); // 응답 시한
            while (System.nanoTime() < deadline) {
                String line = messages.poll(100, TimeUnit.MILLISECONDS); // 다음 수신 프레임
                if (line != null && line.contains(fragment)) { return line; }
            }
            throw new AssertionError("missing " + fragment);
        }
        private void chat(String text) { check(client.send("CHAT|" + text), "chat queued"); } // 정상 통신 확인 요청
        @Override public void close() { client.close(); } // 시험 연결 반환
    }
    private static void check(boolean value, String label) { if (!value) { throw new AssertionError(label); } } // 실패 중단
    private static void pass(String label) { results.add("PASS: " + label); System.out.println("[PASS] " + label); } // 검증 결과 기록
}
