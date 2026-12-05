import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Pattern;

/** 공통 계약 3·4절의 식별자 형식. 공통 record가 생성 시점에 검사해 B의 값이 A의 Codec에 닿기 전에 걸러진다. */
final class ContractIds {
    private static final Pattern ROOM = Pattern.compile("R[1-9][0-9]*");
    private static final Pattern PLAYER = Pattern.compile("P[1-9][0-9]*");
    private static final Pattern MONSTER = Pattern.compile("M[1-9][0-9]*");
    private static final Pattern BULLET = Pattern.compile("B[1-9][0-9]*");
    private static final Pattern UUID = Pattern.compile("[0-9a-f]{32}");
    /** 원장 해시. SHA-256 소문자 16진수(CONTRACT 7절). */
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    /** 규칙 버전·몬스터 종류·스테이지 정의·사유 식별자. 구분자나 공백을 포함하지 않는다. */
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{1,32}");

    private ContractIds() { }

    // 방 ID 형식을 검사한다.
    static String room(String id) { return require(ROOM, id, "room ID"); }

    // 플레이어 ID 형식을 검사한다.
    static String player(String id) { return require(PLAYER, id, "player ID"); }

    // 몬스터 ID 형식을 검사한다.
    static String monster(String id) { return require(MONSTER, id, "monster ID"); }

    // 총알 ID 형식을 검사한다.
    static String bullet(String id) { return require(BULLET, id, "bullet ID"); }

    // UUID 형식의 ID인지 확인한다.
    static String uuid(String id, String name) { return require(UUID, id, name); }

    // 계약에 맞는 토큰 문자열인지 확인한다.
    static String token(String id, String name) { return require(TOKEN, id, name); }

    // SHA-256 해시 문자열 형식을 검사한다.
    static String sha256(String hash, String name) { return require(SHA256, hash, name); }

    /** MATCH_STARTED를 제외한 스테이지 번호는 1부터 시작한다. */
    static int stage(int stageId) {
        if (stageId < 1) { throw new IllegalArgumentException("Stage ID must be 1 or greater"); }
        return stageId;
    }

    /** 비어 있지 않고 중복 없는 참가자 ID 목록의 읽기 전용 사본. */
    static List<String> players(List<String> ids) {
        List<String> copy = List.copyOf(ids);
        if (copy.isEmpty()) { throw new IllegalArgumentException("Participant IDs are required"); }
        copy.forEach(ContractIds::player);
        distinct(copy, "participant IDs");
        return copy;
    }

    /** 비어 있지 않은 식별자 목록의 읽기 전용 사본. 같은 정의를 여러 스테이지에서 재사용할 수 있다. */
    static List<String> tokens(List<String> ids, String name) {
        List<String> copy = List.copyOf(ids);
        if (copy.isEmpty()) { throw new IllegalArgumentException("At least one " + name + " is required"); }
        copy.forEach(id -> token(id, name));
        return copy;
    }

    // ID 목록에 중복이 있는지 확인한다.
    static void distinct(Collection<String> ids, String name) {
        if (new HashSet<>(ids).size() != ids.size()) {
            throw new IllegalArgumentException("Duplicate " + name);
        }
    }

    // 문자열이 지정한 패턴에 맞는지 확인한다.
    private static String require(Pattern pattern, String value, String name) {
        if (value == null || !pattern.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid " + name);
        }
        return value;
    }
}
