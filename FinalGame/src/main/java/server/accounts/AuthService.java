import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public final class AuthService {
    private static final int SALT_BYTES = 16;
    private static final int ITERATIONS = 600_000;
    private static final HexFormat HEX = HexFormat.of();
    private final SecureRandom random = new SecureRandom();
    private final UserStore users;

    // 인증에 사용할 사용자 저장소를 연결한다.
    public AuthService(UserStore users) {
        this.users = Objects.requireNonNull(users);
    }

    // 계정의 공개 프로필을 가져온다.
    AccountProfile profile(String account) { return users.profile(account); }
    // 계정의 닉네임을 바꾼다.
    AccountProfile rename(String account, String nickname) { return users.rename(account, nickname); }

    // 비밀번호를 해시해 새 계정을 저장한다.
    public boolean signup(String username, String password) {
        checkCredentials(username, password);
        byte[] salt = new byte[SALT_BYTES];
        random.nextBytes(salt);
        return users.add(new UserStore.User(UUID.randomUUID().toString().replace("-", ""), username,
                HEX.formatHex(salt), HEX.formatHex(hash(password, salt))));
    }

    // 입력한 비밀번호를 저장된 해시와 비교해 로그인한다.
    public Optional<String> login(String username, String password) {
        checkCredentials(username, password);
        Optional<UserStore.User> user = users.find(username);
        byte[] salt = user.map(value -> HEX.parseHex(value.salt())).orElseGet(() -> new byte[SALT_BYTES]);
        byte[] candidate = hash(password, salt);
        return user.filter(value -> MessageDigest.isEqual(candidate, HEX.parseHex(value.passwordHash())))
                .map(UserStore.User::accountId);
    }

    // 아이디와 비밀번호의 입력 규칙을 확인한다.
    private static void checkCredentials(String username, String password) {
        if (!username.matches("[A-Za-z0-9_]{3,24}") || password.length() < 8 || password.length() > 128) {
            throw new IllegalArgumentException("Invalid credential format");
        }
    }

    // 솔트를 섞어 비밀번호의 PBKDF2 해시를 계산한다.
    private static byte[] hash(String password, byte[] salt) {
        char[] chars = password.toCharArray();
        PBEKeySpec key = new PBEKeySpec(chars, salt, ITERATIONS, 256);
        java.util.Arrays.fill(chars, '\0');
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(key).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Password hashing unavailable", e);
        } finally {
            key.clearPassword();
        }
    }
}
