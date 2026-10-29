import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

public final class DeviceIdentity { // 같은 OS 사용자·저장 경로의 클라이언트들이 공유하는 서명 키
    private final DeviceRegistration registration; // 기본 표시 이름과 공개키
    private final PrivateKey privateKey; // 외부로 내보내지 않는 비밀키

    private DeviceIdentity(DeviceRegistration registration, PrivateKey privateKey) { // 검증된 키 쌍 보관
        this.registration = registration; this.privateKey = privateKey;
    }

    public static DeviceIdentity loadDefault() throws IOException, GeneralSecurityException { // 기본 사용자 저장 위치에서 동일 키 사용
        return load(DeviceStorage.root().resolve("client"));
    }

    public static synchronized DeviceIdentity load(Path directory) throws IOException, GeneralSecurityException { // 최초 동시 실행에서도 하나의 키만 생성
        directory = directory.toAbsolutePath().normalize();
        DeviceStorage.privateDirectory(directory);
        try (FileChannel channel = FileChannel.open(directory.resolve("identity.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                var lock = channel.lock()) { // 프로세스 사이의 생성·읽기 경쟁 방지
            if (!lock.isValid()) { throw new IOException("기기 키 잠금을 얻지 못했습니다."); }
            Path file = directory.resolve("identity.key"); // 앱 전용 비밀키 저장 파일
            if (!Files.exists(file)) {
                var pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair(); // 최초 실행의 기기 키 쌍
                String publicKey = Base64.getUrlEncoder().withoutPadding().encodeToString(pair.getPublic().getEncoded()); // 공개 인코딩
                String secret = Base64.getUrlEncoder().withoutPadding().encodeToString(pair.getPrivate().getEncoded()); // 로컬 저장용 비밀 인코딩
                DeviceStorage.atomicWrite(file, "NGIDENTITY1\n" + publicKey + "\n" + secret + "\n");
            }
            String[] fields = DeviceStorage.read(file, 1024).strip().split("\n", -1); // 기존 키 파일의 필드
            if (fields.length != 3 || !fields[0].equals("NGIDENTITY1") || fields[2].length() > 128) {
                throw new IOException("기기 키 파일이 손상되었습니다. 자동으로 교체하지 않습니다.");
            }
            DeviceRegistration registration = new DeviceRegistration("내 PC", fields[1]); // 같은 공개키에서 식별자 재현
            PrivateKey key = KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(Base64.getUrlDecoder().decode(fields[2]))); // 저장한 서명 키
            DeviceIdentity identity = new DeviceIdentity(registration, key); // 복원한 기기
            byte[] check = "NETWORK_GAME_KEY_PAIR_CHECK".getBytes(java.nio.charset.StandardCharsets.UTF_8); // 키 쌍 일치 확인용 메시지
            if (!DeviceAuthentication.verify(registration.publicKey(), check, identity.sign(check))) {
                throw new IOException("기기 공개키와 비밀키가 일치하지 않습니다.");
            }
            return identity;
        }
    }

    public String id() { return registration.id(); } // 서버에 등록할 공개키 지문
    public DeviceRegistration registration(String name) { return new DeviceRegistration(name, registration.encodedKey()); } // 공개 등록 정보 생성

    public String sign(byte[] message) throws GeneralSecurityException { // 이번 연결의 확인값에 서명
        Signature signature = Signature.getInstance("Ed25519"); // 표준 서명 구현
        signature.initSign(privateKey); signature.update(message);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(signature.sign());
    }
}
