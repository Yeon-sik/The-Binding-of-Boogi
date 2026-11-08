import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class MemoryUserStore implements UserStore {
    private final ConcurrentHashMap<String, User> users = new ConcurrentHashMap<>();

    @Override
    public Optional<User> find(String username) {
        return Optional.ofNullable(users.get(username));
    }

    @Override
    public boolean add(User user) {
        return users.putIfAbsent(user.username(), user) == null;
    }
}
