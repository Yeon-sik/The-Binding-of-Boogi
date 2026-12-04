import java.util.Optional;

public interface UserStore {
    record User(String accountId, String username, String salt, String passwordHash) { }

    AccountProfile profile(String accountId);
    AccountProfile rename(String accountId, String nickname);

    Optional<User> find(String username);

    /** 이름이 이미 있으면 기존 계정을 보존한다. */
    boolean add(User user);
}
