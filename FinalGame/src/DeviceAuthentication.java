import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Base64;
import java.util.concurrent.TimeUnit;

public final class DeviceAuthentication { // TLS 서버·접속 코드·기기·연결별 난수에 묶인 서명 인증
    private DeviceAuthentication() { } // 인증 도우미 생성 방지

    public static byte[] challenge(String fingerprint, String token, String id, String nonce) { // 다른 서버와 연결에서 재사용할 수 없는 서명 대상
        return ("NETWORK_GAME_DEVICE_AUTH_V3\n" + fingerprint + "\n" + token + "\n" + id + "\n" + nonce).getBytes(StandardCharsets.UTF_8);
    }

    public static boolean verify(PublicKey key, byte[] challenge, String proof) throws GeneralSecurityException { // 공개키 보유 주장 대신 실제 비밀키 서명 검사
        if (proof == null || !proof.matches("[A-Za-z0-9_-]{86}")) { return false; }
        Signature verifier = Signature.getInstance("Ed25519"); // 표준 검증 구현
        verifier.initVerify(key); verifier.update(challenge);
        return verifier.verify(Base64.getUrlDecoder().decode(proof));
    }

    public static void authenticateClient(BoundedLineReader in, BufferedWriter out, DeviceIdentity identity,
            NetworkSecurity.JoinCode code, long deadline) throws IOException, GeneralSecurityException { // 기존 인증 기한 안에서 기기 보유 증명
        out.write("AUTH|" + GameProtocol.VERSION + "|" + code.token() + "|" + identity.id() + "\n"); out.flush();
        String response = in.readLine(remainingMillis(deadline)); // 서버가 보낸 일회용 확인값
        if ("ERROR|DEVICE_NOT_REGISTERED".equals(response)) {
            throw new IOException("등록되지 않은 기기입니다. 등록 파일을 서버의 approved-devices 폴더에 넣어주세요.");
        }
        if (response == null || !response.matches("CHALLENGE\\|[A-Za-z0-9_-]{32}")) { throw new IOException("서버 참가 인증 실패"); }
        String nonce = response.substring(10); // 이번 연결에서만 유효한 서버 난수
        out.write("PROOF|" + identity.sign(challenge(code.fingerprint(), code.token(), identity.id(), nonce)) + "\n"); out.flush();
        if (!"AUTH_OK".equals(in.readLine(remainingMillis(deadline)))) { throw new IOException("기기 인증 실패 또는 등록 해제됨"); }
    }

    public static int remainingMillis(long deadline) throws IOException { // 인증 전체의 절대 시한 유지
        long remaining = deadline - System.nanoTime(); // 남은 인증 시간
        if (remaining <= 0) { throw new IOException("인증 제한 시간 초과"); }
        return (int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining));
    }
}
