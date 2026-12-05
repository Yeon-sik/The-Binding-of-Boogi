import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class MemoryUserStore implements UserStore {
    private final ConcurrentHashMap<String, User> users = new ConcurrentHashMap<>();

    private final java.util.Map<String, AccountProfile> profiles = new java.util.HashMap<>();
    private final java.util.Set<String> tags = new java.util.HashSet<>();

    // 프로필을 조회하고 처음이면 고유 태그를 발급한다.
    @Override
    public synchronized AccountProfile profile(String account) {
        return profiles.computeIfAbsent(account, key -> {
            String tag;
            do { tag = AccountProfile.newTag(); } while (!tags.add(tag));
            return new AccountProfile(null, tag);
        });
    }

    // 계정 태그를 유지한 채 닉네임을 저장한다.
    @Override
    public synchronized AccountProfile rename(String account, String nickname) {
        AccountProfile next = new AccountProfile(AccountProfile.checkedName(nickname), profile(account).tag());
        profiles.put(account, next);
        return next;
    }

    // 메모리에서 아이디로 가입 정보를 찾는다.
    @Override
    public Optional<User> find(String username) {
        return Optional.ofNullable(users.get(username));
    }

    // 같은 아이디가 없을 때만 계정을 저장한다.
    @Override
    public boolean add(User user) {
        return users.putIfAbsent(user.username(), user) == null;
    }
}
