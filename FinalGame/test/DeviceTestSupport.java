import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLSocket;

public final class DeviceTestSupport { // 회귀 시험이 실제 사용자 키 대신 격리된 등록 정보를 사용하도록 준비
    private DeviceTestSupport() { } // 테스트 도우미 생성 방지
    public static void prepare(Path artifacts) throws Exception { // 시험 저장소의 기본 기기를 명시적으로 사전 승인
        System.setProperty("networkgame.dataDir", artifacts.resolve("device-data").toAbsolutePath().toString());
        try (DeviceRegistry registry = new DeviceRegistry(DeviceStorage.root().resolve("server"))) {
            registry.replace(List.of(DeviceIdentity.loadDefault().registration("회귀 시험 PC")));
        }
    }
    public static void client(SSLSocket socket, BoundedLineReader reader, NetworkSecurity.JoinCode code) throws Exception { // 실제 클라이언트 인증과 같은 서명 교환
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8)); // TLS 출력
        DeviceAuthentication.authenticateClient(reader, writer, DeviceIdentity.loadDefault(), code,
                System.nanoTime() + TimeUnit.SECONDS.toNanos(5));
    }
    public static void server(SSLSocket socket, BoundedLineReader reader, String fingerprint, String token) throws Exception { // 악성 응답·송신 정체 시험의 정상 인증 단계
        DeviceIdentity device = DeviceIdentity.loadDefault(); // 사전 승인한 시험 키
        if (!("AUTH|" + GameProtocol.VERSION + "|" + token + "|" + device.id()).equals(reader.readLine(5000))) {
            throw new AssertionError("test server auth");
        }
        String nonce = NetworkSecurity.newToken(); // 시험 연결 전용 난수
        socket.getOutputStream().write(("CHALLENGE|" + nonce + "\n").getBytes(StandardCharsets.UTF_8));
        socket.getOutputStream().flush();
        String proof = reader.readLine(5000); // 기기 서명
        if (proof == null || !proof.startsWith("PROOF|") || !DeviceAuthentication.verify(device.registration("test").publicKey(),
                DeviceAuthentication.challenge(fingerprint, token, device.id(), nonce), proof.substring(6))) {
            throw new AssertionError("test server device proof");
        }
    }
}
