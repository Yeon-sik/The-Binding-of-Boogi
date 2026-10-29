import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HexFormat;

public record DeviceRegistration(String name, String encodedKey) { // 공유 가능한 이름·공개키 등록 정보; 비밀키 없음
    public DeviceRegistration { // 저장·수신 경계에서 이름과 Ed25519 공개키 형식 검사
        if (name == null || name.isBlank() || name.codePointCount(0, name.length()) > 40
                || name.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT)) {
            throw new IllegalArgumentException("기기 이름은 제어 문자 없이 1~40자입니다.");
        }
        try { decode(encodedKey); } catch (GeneralSecurityException e) { throw new IllegalArgumentException("잘못된 기기 공개키", e); }
    }

    public String id() { // 공개키 전체의 SHA-256을 등록 식별자로 사용
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(publicKey().getEncoded())); }
        catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    public PublicKey publicKey() { // 검증된 Ed25519 공개키 복원
        try { return decode(encodedKey); } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    public String encode() { // 줄 단위 승인 목록과 등록 파일의 공통 포맷
        return "NGDEVICE1|" + Base64.getUrlEncoder().withoutPadding().encodeToString(name.getBytes(StandardCharsets.UTF_8)) + "|" + encodedKey;
    }

    public static DeviceRegistration parse(String text) { // 경계를 넘어온 등록 정보 검증
        String[] fields = text.strip().split("\\|", -1); // 버전·이름·공개키
        if (fields.length != 3 || !fields[0].equals("NGDEVICE1") || fields[1].length() > 256) {
            throw new IllegalArgumentException("기기 등록 파일 형식이 올바르지 않습니다.");
        }
        try {
            String name = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(Base64.getUrlDecoder().decode(fields[1]))).toString(); // 엄격한 UTF-8 이름
            return new DeviceRegistration(name, fields[2]);
        } catch (java.nio.charset.CharacterCodingException e) { throw new IllegalArgumentException("이름 인코딩 오류", e); }
    }

    public static DeviceRegistration read(Path file) throws IOException { // 호스트가 선택한 공개 등록 파일 읽기
        return parse(DeviceStorage.read(file, 1024));
    }

    public void export(Path file) throws IOException { // 기존 파일을 덮어쓰지 않고 공개 정보만 내보내기
        Files.writeString(file, encode() + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }

    private static PublicKey decode(String encoded) throws GeneralSecurityException { // 다른 알고리즘·비정규 키 인코딩 거절
        if (encoded == null || !encoded.matches("[A-Za-z0-9_-]{59}")) { throw new IllegalArgumentException("공개키 길이 오류"); }
        byte[] bytes = Base64.getUrlDecoder().decode(encoded); // X.509 공개키 바이트
        PublicKey key = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(bytes)); // 표준 공개키 복원
        if (bytes.length != 44 || !Base64.getUrlEncoder().withoutPadding().encodeToString(key.getEncoded()).equals(encoded)) {
            throw new IllegalArgumentException("공개키 인코딩 오류");
        }
        return key;
    }
}
