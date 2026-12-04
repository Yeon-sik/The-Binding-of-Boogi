import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class MemoryUserStore implements UserStore {
    private final ConcurrentHashMap<String, User> users = new ConcurrentHashMap<>();

    private final java.util.Map<String, AccountProfile> profiles = new java.util.HashMap<>();
    private final java.util.Set<String> tags = new java.util.HashSet<>();

    @Override
    public synchronized AccountProfile profile(String account) {
        return profiles.computeIfAbsent(account, key -> {
            String tag;
            do { tag = AccountProfile.newTag(); } while (!tags.add(tag));
            return new AccountProfile(null, tag);
        });
    }

    @Override
    public synchronized AccountProfile rename(String account, String nickname) {
        AccountProfile next = new AccountProfile(AccountProfile.checkedName(nickname), profile(account).tag());
        profiles.put(account, next);
        return next;
    }

    @Override
    public Optional<User> find(String username) {
        return Optional.ofNullable(users.get(username));
    }

    @Override
    public boolean add(User user) {
        return users.putIfAbsent(user.username(), user) == null;
    }
}
