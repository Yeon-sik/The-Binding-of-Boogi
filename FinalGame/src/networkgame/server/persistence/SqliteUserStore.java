package networkgame.server.persistence;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Optional;

import networkgame.net.IdentityStorage;

// SQLite accounts 테이블에서 계정 ID와 비밀번호 검증에 필요한 값만 읽고 쓴다.
public final class SqliteUserStore implements UserStore, AutoCloseable {
    private final Connection connection;

    public SqliteUserStore(Path database) throws IOException {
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

    // 파라미터를 SQL에 바인딩해 계정을 추가하고, 같은 이름이면 삽입하지 않는다.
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
    public synchronized void close() throws IOException {
        try { connection.close(); }
        catch (SQLException e) { throw new IOException("Cannot close SQLite account database", e); }
    }
}
