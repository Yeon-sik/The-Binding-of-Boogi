package networkgame.net;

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

import networkgame.protocol.GameProtocol;

// 서버 인증서와 TLS 설정을 관리하고 클라이언트가 서버 지문을 확인할 수 있게 한다.
public final class NetworkSecurity { // 영속 서버 인증서와 고정 지문으로 TLS 연결을 검증
    public record Identity(SSLContext context, String fingerprint) { } // 서버의 TLS 설정과 공개 인증서 지문
    private static final SecureRandom RANDOM = new SecureRandom();
    private NetworkSecurity() { }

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

    public static Identity createIdentity() throws IOException, GeneralSecurityException {
        return createIdentity(ConnectionSettings.identityDirectory());
    }

    // 정해진 저장 경로에서 기존 인증서를 불러오고, 처음 실행할 때만 새 인증서를 생성한다.
    /** Load a stable identity. Corrupt/incomplete stores fail closed, never rotate silently. */
    public static Identity createIdentity(Path directory) throws IOException, GeneralSecurityException {
        directory = ConnectionSettings.validateIdentityDirectory(directory);
        IdentityStorage.privateDirectory(directory);
        Path storeFile = directory.resolve("server.p12");
        Path passwordFile = directory.resolve("server.password");
        Path lockFile = directory.resolve("identity.lock");
        if (Files.isSymbolicLink(lockFile)) { throw new IOException("Identity lock must not be a symlink"); }
        try (var channel = java.nio.channels.FileChannel.open(lockFile,
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE);
                var lock = channel.tryLock()) {
            if (lock == null || !lock.isValid()) { throw new IOException("Identity is being initialized by another server"); }
            if (!Files.exists(storeFile, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                    && !Files.exists(passwordFile, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                byte[] random = new byte[32];
                RANDOM.nextBytes(random);
                String password = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
                // Publish the password first. Interrupted initialization requires operator recovery.
                Files.writeString(passwordFile, password, StandardCharsets.US_ASCII,
                        java.nio.file.StandardOpenOption.CREATE_NEW);
                IdentityStorage.privateFile(passwordFile);
                Path temporary = Files.createTempDirectory(directory, ".initializing-");
                IdentityStorage.privateDirectory(temporary);
                try {
                    generateStore(temporary.resolve("server.p12"), password);
                    IdentityStorage.privateFile(temporary.resolve("server.p12"));
                    Files.move(temporary.resolve("server.p12"), storeFile, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                } finally {
                    Files.deleteIfExists(temporary.resolve("server.p12"));
                    Files.deleteIfExists(temporary);
                }
            }
            IdentityStorage.privateFile(passwordFile);
            IdentityStorage.privateFile(storeFile);
            if (Files.size(passwordFile) != 43 || Files.size(storeFile) > 65536) {
                throw new IOException("Invalid identity files; restore the identity backup");
            }
            char[] secret = Files.readString(passwordFile, StandardCharsets.US_ASCII).toCharArray();
            try {
                KeyStore store = KeyStore.getInstance("PKCS12");
                try (InputStream input = Files.newInputStream(storeFile)) { store.load(input, secret); }
                X509Certificate certificate = (X509Certificate) store.getCertificate("server");
                if (certificate == null || !store.isKeyEntry("server")) { throw new IOException("Missing server identity"); }
                certificate.checkValidity();
                KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
                managers.init(store, secret);
                SSLContext context = SSLContext.getInstance("TLSv1.3");
                context.init(managers.getKeyManagers(), null, RANDOM);
                String fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(certificate.getEncoded()));
                return new Identity(context, fingerprint);
            } finally { Arrays.fill(secret, '\0'); }
        }
    }

    private static void generateStore(Path storeFile, String password) throws IOException {
        Path keytool = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool");
        if (!Files.isRegularFile(keytool)) { throw new IOException("JDK keytool is required to initialize TLS identity"); }
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(keytool.toString(), "-genkeypair", // 사용자 입력을 명령으로 실행하지 않는 도구 호출
                    "-alias", "server", "-keyalg", "EC", "-groupname", "secp256r1",
                    "-sigalg", "SHA256withECDSA", "-dname", "CN=Network Game Session",
                    "-validity", "3650", "-ext", "EKU=serverAuth", "-ext", "KU=digitalSignature",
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
                throw new IOException("인증서 생성 실패: Java와 identity 폴더 권한을 확인하세요.");
            }
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
                try { process.waitFor(5, TimeUnit.SECONDS); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
        }
    }

    // 설정에 넣은 인증서 지문과 서버가 제시한 인증서를 대조하는 TLS 컨텍스트를 만든다.
    public static SSLContext clientContext(String expectedFingerprint) throws GeneralSecurityException { // 설정한 지문과 같은 인증서만 신뢰하는 클라이언트 TLS 생성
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
                    throw new CertificateException("설정한 fingerprint와 서버 인증서가 일치하지 않습니다.");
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
