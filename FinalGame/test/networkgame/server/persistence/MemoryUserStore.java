package networkgame.server.persistence;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

// 파일이나 DB 없이 회원가입과 로그인 흐름을 확인할 수 있도록 계정 정보를 메모리에 보관한다.
public final class MemoryUserStore implements UserStore {
    private final ConcurrentHashMap<String, User> users = new ConcurrentHashMap<>();

    @Override
    public Optional<User> find(String username) {
        return Optional.ofNullable(users.get(username));
    }

    // 이미 같은 사용자 이름으로 등록된 계정이 있을 때 기존 값을 유지한다.
    @Override
    public boolean add(User user) {
        return users.putIfAbsent(user.username(), user) == null;
    }
}
