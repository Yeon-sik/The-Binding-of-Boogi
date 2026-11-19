package networkgame.game.legacy;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

// v5 원장의 한 이벤트를 나타낸다. 이전 해시를 항목에 포함해 앞선 기록과 연결한다.
public record LedgerEntry(String epoch, int sequence, String type, String payload,
        String previousHash, String hash) { // 한 라운드에서 승인된 불변 이벤트
    public String message() { // 송신할 원장 한 줄 생성
        return "EVENT|" + epoch + "|" + sequence + "|" + type + "|" + payload + "|" + previousHash + "|" + hash;
    }

    // 이벤트의 순번과 내용을 이전 해시와 함께 해시해 새 항목을 만든다.
    public static LedgerEntry create(String epoch, int sequence, String type, String payload, String previous) { // 정규화된 내용에 SHA-256 연결
        return new LedgerEntry(epoch, sequence, type, payload, previous,
                digest(epoch + "\n" + sequence + "\n" + type + "\n" + payload + "\n" + previous));
    }

    // 수신한 이벤트 줄을 나누어 원장 검증에 사용할 항목으로 읽는다.
    public static LedgerEntry parse(String message) { // 원장 프레임 형식·길이 검증
        String[] f = message.split("\\|", -1); // 이벤트를 구성하는 필드
        if (f.length != 7 || !f[0].equals("EVENT") || !validEpoch(f[1])
                || !f[2].matches("[1-9][0-9]{0,2}") || !f[3].matches("[A-Z]{2,8}")
                || !f[4].matches("[A-Za-z0-9_,]{1,400}") || !validHash(f[5]) || !validHash(f[6])) {
            throw new IllegalArgumentException("잘못된 원장 형식");
        }
        return new LedgerEntry(f[1], Integer.parseInt(f[2]), f[3], f[4], f[5], f[6]);
    }

    public static String genesis(String epoch) { // 라운드 ID를 포함한 최초 비교 기준 생성
        return digest("NETWORK_GAME_V2\n" + epoch);
    }

    public static boolean validEpoch(String value) { // 라운드 ID 형식 검사
        return value.matches("[a-f0-9]{32}");
    }

    public static boolean validHash(String value) { // SHA-256 소문자 16진수 형식 검사
        return value.matches("[a-f0-9]{64}");
    }

    private static String digest(String value) { // UTF-8 바이트의 SHA-256 계산
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256을 사용할 수 없습니다.", e);
        }
    }
}
