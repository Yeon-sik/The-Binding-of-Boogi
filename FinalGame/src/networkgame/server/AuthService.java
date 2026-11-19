package networkgame.server;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import networkgame.server.persistence.UserStore;

// 계정 저장소를 사용해 회원가입과 로그인에 필요한 비밀번호 검증을 처리한다.
public final class AuthService {
    private static final int SALT_BYTES = 16;
    private static final int ITERATIONS = 600_000;
    private static final HexFormat HEX = HexFormat.of();
    private final SecureRandom random = new SecureRandom();
    private final UserStore users;

    public AuthService(UserStore users) {
        this.users = Objects.requireNonNull(users);
    }

    // 새 계정 ID와 솔트를 만들고 비밀번호에서 계산한 해시를 저장한다.
    public boolean signup(String username, String password) {
        checkCredentials(username, password);
        byte[] salt = new byte[SALT_BYTES];
        random.nextBytes(salt);
        return users.add(new UserStore.User(UUID.randomUUID().toString().replace("-", ""), username,
                HEX.formatHex(salt), HEX.formatHex(hash(password, salt))));
    }

    // 저장된 솔트로 입력 비밀번호를 해시해 계정의 저장값과 비교한다.
    public Optional<String> login(String username, String password) {
        checkCredentials(username, password);
        Optional<UserStore.User> user = users.find(username);
        byte[] salt = user.map(value -> HEX.parseHex(value.salt())).orElseGet(() -> new byte[SALT_BYTES]);
        byte[] candidate = hash(password, salt);
        return user.filter(value -> MessageDigest.isEqual(candidate, HEX.parseHex(value.passwordHash())))
                .map(UserStore.User::accountId);
    }

    private static void checkCredentials(String username, String password) {
        if (!username.matches("[A-Za-z0-9_]{3,24}") || password.length() < 8 || password.length() > 128) {
            throw new IllegalArgumentException("Invalid credential format");
        }
    }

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
