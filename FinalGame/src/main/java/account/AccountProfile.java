import java.security.SecureRandom;
import java.text.Normalizer;

/** 로그인 아이디와 분리된 공개 프로필. 닉네임은 중복 가능하고 태그는 계정에 고정된다. */
public record AccountProfile(String nickname, String tag) {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";

    // 닉네임과 계정 태그 형식을 검사한다.
    public AccountProfile {
        if (nickname != null) { nickname = checkedName(nickname); }
        if (tag == null || !tag.matches("#[0-9A-Z]{8}")) { throw new IllegalArgumentException("Invalid tag"); }
    }

    // 닉네임을 정규화하고 허용된 글자와 길이를 검사한다.
    static String checkedName(String value) {
        String name = Normalizer.normalize(value.strip(), Normalizer.Form.NFC);
        if (!name.matches("[가-힣ㄱ-ㅎㅏ-ㅣA-Za-z0-9_]{1,12}")) {
            throw new IllegalArgumentException("Invalid nickname");
        }
        return name;
    }

    // 계정에 발급할 무작위 태그를 만든다.
    static String newTag() {
        StringBuilder tag = new StringBuilder("#");
        for (int i = 0; i < 8; i++) { tag.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length()))); }
        return tag.toString();
    }
}
