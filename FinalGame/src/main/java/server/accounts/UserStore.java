import java.util.Optional;

public interface UserStore {
    record User(String accountId, String username, String salt, String passwordHash) { }

    // 계정 ID로 공개 프로필을 가져온다.
    AccountProfile profile(String accountId);
    // 계정의 닉네임을 저장하고 갱신된 프로필을 반환한다.
    AccountProfile rename(String accountId, String nickname);

    // 아이디로 가입 정보를 조회한다.
    Optional<User> find(String username);

    /** 이름이 이미 있으면 기존 계정을 보존한다. */
    boolean add(User user);
}
