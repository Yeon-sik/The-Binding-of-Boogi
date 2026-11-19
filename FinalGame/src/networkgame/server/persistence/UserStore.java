package networkgame.server.persistence;

import java.util.Optional;

// 인증 코드가 계정을 조회하고 저장하는 방식만 정의해 메모리와 SQLite 구현을 교체할 수 있게 한다.
public interface UserStore {
    record User(String accountId, String username, String salt, String passwordHash) { }

    Optional<User> find(String username);

    /** 이름이 이미 있으면 기존 계정을 보존한다. */
    boolean add(User user);
}
