import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Optional;

final class SqliteUserStore implements UserStore, AutoCloseable {
    private final Connection connection;

    SqliteUserStore(Path database) throws IOException {
        IdentityStorage.privateDirectory(database.getParent());
        if (Files.exists(database, LinkOption.NOFOLLOW_LINKS)) {
            IdentityStorage.privateFile(database);
        }
        try {
            connection = DriverManager.getConnection("jdbc:sqlite:" + database.toUri().toASCIIString());
        } catch (SQLException e) {
            throw new IOException("Cannot open SQLite account database: " + database, e);
        }
        try (var statement = connection.createStatement()) {
            statement.execute("PRAGMA busy_timeout = 3000");
            statement.execute("PRAGMA synchronous = FULL");
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS accounts (
                        account_id TEXT NOT NULL PRIMARY KEY,
                        username TEXT NOT NULL UNIQUE,
                        salt TEXT NOT NULL,
                        password_hash TEXT NOT NULL
                    ) STRICT
                    """);
            var columns = new java.util.HashSet<String>();
            try (var rows = statement.executeQuery("PRAGMA table_info(accounts)")) {
                while (rows.next()) { columns.add(rows.getString("name")); }
            }
            if (!columns.contains("nickname")) { statement.execute("ALTER TABLE accounts ADD COLUMN nickname TEXT"); }
            if (!columns.contains("tag")) { statement.execute("ALTER TABLE accounts ADD COLUMN tag TEXT"); }
            statement.execute("CREATE UNIQUE INDEX IF NOT EXISTS accounts_tag ON accounts(tag)");
            IdentityStorage.privateFile(database);
        } catch (IOException | SQLException e) {
            try { connection.close(); } catch (SQLException cleanup) { e.addSuppressed(cleanup); }
            throw new IOException("Cannot initialize SQLite account database: " + database, e);
        }
    }

    @Override
    public synchronized Optional<User> find(String username) {
        try (var query = connection.prepareStatement(
                "SELECT account_id, salt, password_hash FROM accounts WHERE username = ?")) {
            query.setString(1, username);
            try (var row = query.executeQuery()) {
                if (!row.next()) { return Optional.empty(); }
                return Optional.of(new User(row.getString(1), username, row.getString(2), row.getString(3)));
            }
        } catch (SQLException e) {
            throw new UncheckedIOException("SQLite account lookup failed", new IOException(e));
        }
    }

    @Override
    public synchronized boolean add(User user) {
        try (var insert = connection.prepareStatement("""
                INSERT INTO accounts (account_id, username, salt, password_hash) VALUES (?, ?, ?, ?)
                ON CONFLICT (username) DO NOTHING
                """)) {
            insert.setString(1, user.accountId());
            insert.setString(2, user.username());
            insert.setString(3, user.salt());
            insert.setString(4, user.passwordHash());
            return insert.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new UncheckedIOException("SQLite account write failed", new IOException(e));
        }
    }

    @Override
    public synchronized AccountProfile profile(String account) {
        try (var read = connection.prepareStatement("SELECT nickname,tag FROM accounts WHERE account_id=?");
                var assign = connection.prepareStatement("UPDATE OR IGNORE accounts SET tag=? WHERE account_id=? AND tag IS NULL")) {
            read.setString(1, account);
            assign.setString(2, account);
            // 동시에 로그인하거나 난수가 겹쳐도 이미 발급된 태그를 덮어쓰지 않는다.
            for (int attempt = 0; attempt <= 16; attempt++) {
                try (var row = read.executeQuery()) {
                    if (!row.next()) { throw new SQLException("Unknown account"); }
                    if (row.getString(2) != null) { return new AccountProfile(row.getString(1), row.getString(2)); }
                }
                if (attempt < 16) {
                    assign.setString(1, AccountProfile.newTag());
                    assign.executeUpdate();
                }
            }
            throw new SQLException("Could not allocate unique tag");
        } catch (SQLException e) {
            throw new UncheckedIOException("SQLite profile lookup failed", new IOException(e));
        }
    }

    @Override
    public synchronized AccountProfile rename(String account, String nickname) {
        try (var update = connection.prepareStatement("UPDATE accounts SET nickname=? WHERE account_id=?")) {
            update.setString(1, AccountProfile.checkedName(nickname));
            update.setString(2, account);
            if (update.executeUpdate() != 1) { throw new SQLException("Unknown account"); }
            return profile(account);
        } catch (SQLException e) {
            throw new UncheckedIOException("SQLite nickname update failed", new IOException(e));
        }
    }

    @Override
    public synchronized void close() throws IOException {
        try { connection.close(); }
        catch (SQLException e) { throw new IOException("Cannot close SQLite account database", e); }
    }
}
