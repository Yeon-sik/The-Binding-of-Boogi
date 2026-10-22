import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;

public final class NetworkSecurity { // 실행별 인증서와 참가 코드로 암호화 연결을 검증
    public record Identity(SSLContext context, String fingerprint) { } // 서버의 TLS 설정과 공개 인증서 지문
    public record JoinCode(String fingerprint, String token) { // 사용자가 신뢰하는 경로로 전달받은 참가 정보
        @Override
        public String toString() { // 실수로 참가 비밀이 로그에 출력되는 것을 방지
            return "JoinCode[비공개]";
        }
    }

    private static final SecureRandom RANDOM = new SecureRandom(); // 운영체제 난수 기반 비밀 생성기

    private NetworkSecurity() { } // 유틸리티 객체 생성 방지

    public static String newToken() { // 추측하기 어려운 192비트 참가 비밀 생성
        byte[] bytes = new byte[24]; // 참가 코드에 사용할 난수
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String joinCode(String fingerprint, String token) { // 서버 지문과 참가 비밀을 복사 가능한 한 줄로 구성
        String code = "NG1:" + fingerprint + ":" + token; // 버전이 포함된 참가 코드
        parseJoinCode(code);
        return code;
    }

    public static JoinCode parseJoinCode(String code) { // 참가 코드의 길이와 문자 형식을 엄격히 검사
        if (code == null || !code.matches("NG1:[0-9a-fA-F]{64}:[A-Za-z0-9_-]{32}")) {
            throw new IllegalArgumentException("서버 화면의 접속 코드를 정확히 입력하세요.");
        }
        return new JoinCode(code.substring(4, 68).toLowerCase(java.util.Locale.ROOT), code.substring(69));
    }

    public static boolean tokenMatches(String expected, String actual) { // 인증 비밀을 내용에 따른 조기 종료 없이 비교
        return actual != null && actual.length() == 32 && MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.US_ASCII), actual.getBytes(StandardCharsets.US_ASCII));
    }

    public static boolean validFrame(String message) { // 줄 주입·제어 문자·과대 메시지를 전송 전에 거절
        if (message == null || message.length() > GameProtocol.MAX_FRAME_BYTES) {
            return false;
        }
        for (int i = 0; i < message.length(); i++) { // 메시지 문자와 잘못된 서로게이트 검사 위치
            char value = message.charAt(i); // 현재 검사 문자
            if (Character.isISOControl(value)) {
                return false;
            }
            if (Character.isHighSurrogate(value)) {
                if (++i >= message.length() || !Character.isLowSurrogate(message.charAt(i))) {
                    return false;
                }
            } else if (Character.isLowSurrogate(value)) {
                return false;
            }
        }
        return message.getBytes(StandardCharsets.UTF_8).length <= GameProtocol.MAX_FRAME_BYTES;
    }

    public static Identity createIdentity() throws IOException, GeneralSecurityException { // 서버 실행마다 새 인증서를 만들고 개인키 파일은 즉시 정리
        Path keytool = Path.of(System.getProperty("java.home"), "bin", // 동봉된 Java의 고정 도구 경로
                System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool");
        if (!Files.isRegularFile(keytool)) {
            throw new IOException("인증서 생성 도구가 없습니다. 서버 배포 폴더 전체를 사용하세요.");
        }
        Path directory = Files.createTempDirectory("network-game-identity-"); // 이번 실행만 사용하는 임시 보관소
        Path storeFile = directory.resolve("identity.p12"); // 난수 암호로 보호할 임시 개인키 저장소
        String password = newToken(); // 파일이 남더라도 개인키를 보호하는 일회용 암호
        char[] secret = password.toCharArray(); // 키 저장소 API에 전달할 암호
        Process process = null; // 고정된 인수로 실행하는 인증서 생성 프로세스
        try {
            ProcessBuilder builder = new ProcessBuilder(keytool.toString(), "-genkeypair", // 사용자 입력을 명령으로 실행하지 않는 도구 호출
                    "-alias", "server", "-keyalg", "EC", "-groupname", "secp256r1",
                    "-sigalg", "SHA256withECDSA", "-dname", "CN=Network Game Session",
                    "-validity", "7", "-ext", "EKU=serverAuth", "-ext", "KU=digitalSignature",
                    "-storetype", "PKCS12", "-keystore", storeFile.toString(),
                    "-storepass:env", "NETWORK_GAME_KEY_PASSWORD", "-noprompt");
            builder.environment().put("NETWORK_GAME_KEY_PASSWORD", password);
            builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            builder.redirectError(ProcessBuilder.Redirect.DISCARD);
            process = builder.start();
            try {
                if (!process.waitFor(30, TimeUnit.SECONDS)) {
                    throw new IOException("인증서 생성 시간이 초과되었습니다.");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("인증서 생성이 중단되었습니다.", e);
            }
            if (process.exitValue() != 0) {
                throw new IOException("인증서 생성 실패: 동봉된 Java와 임시 폴더 권한을 확인하세요.");
            }
            KeyStore store = KeyStore.getInstance("PKCS12"); // 실행 중에만 유지할 서버 개인키
            try (InputStream input = Files.newInputStream(storeFile)) { // 암호화된 임시 저장소 입력
                store.load(input, secret);
            }
            KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()); // TLS 서버 인증서 공급자
            managers.init(store, secret);
            SSLContext context = SSLContext.getInstance("TLSv1.3"); // 최신 TLS만 사용하는 서버 문맥
            context.init(managers.getKeyManagers(), null, RANDOM);
            String fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256") // 인증서 전체를 고정하는 공개 지문
                    .digest(store.getCertificate("server").getEncoded()));
            return new Identity(context, fingerprint);
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
                try {
                    process.waitFor(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            Arrays.fill(secret, '\0');
            Files.deleteIfExists(storeFile);
            Files.deleteIfExists(directory);
        }
    }

    public static SSLContext clientContext(String expectedFingerprint) throws GeneralSecurityException { // 참가 코드와 같은 인증서만 신뢰하는 클라이언트 TLS 생성
        if (expectedFingerprint == null || !expectedFingerprint.matches("[0-9a-fA-F]{64}")) {
            throw new IllegalArgumentException("서버 인증서 지문 형식이 올바르지 않습니다.");
        }
        SSLContext context = SSLContext.getInstance("TLSv1.3"); // 클라이언트 암호화 설정
        context.init(null, new TrustManager[] {new PinnedTrustManager(HexFormat.of().parseHex(expectedFingerprint))}, RANDOM);
        return context;
    }

    private static final class PinnedTrustManager extends X509ExtendedTrustManager { // 전달받은 지문과 일치하는 서버 인증서만 허용
        private final byte[] expected; // 신뢰 경로로 확인한 인증서 SHA-256

        private PinnedTrustManager(byte[] expected) { // 비교할 지문 보관
            this.expected = expected.clone();
        }

        private void verify(X509Certificate[] chain) throws CertificateException { // 유효 기간과 인증서 지문을 확인
            if (chain == null || chain.length == 0) {
                throw new CertificateException("서버 인증서가 없습니다.");
            }
            chain[0].checkValidity();
            try {
                if (!MessageDigest.isEqual(expected, MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded()))) {
                    throw new CertificateException("접속 코드와 서버 인증서가 일치하지 않습니다.");
                }
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new CertificateException("인증서 확인 실패", e);
            }
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException { // 일반 TLS 서버 인증
            verify(chain);
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) throws CertificateException { // 소켓 TLS 서버 인증
            verify(chain);
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) throws CertificateException { // 엔진 TLS 서버 인증
            verify(chain);
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException { // 이 문맥의 클라이언트 인증서 사용 거절
            throw new CertificateException("클라이언트 인증서 문맥이 아닙니다.");
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) throws CertificateException { // 소켓의 클라이언트 인증서 사용 거절
            checkClientTrusted(chain, authType);
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) throws CertificateException { // 엔진의 클라이언트 인증서 사용 거절
            checkClientTrusted(chain, authType);
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() { // 공인 인증기관 대신 지정된 인증서만 신뢰
            return new X509Certificate[0];
        }
    }
}
