import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** 같은 DB의 진행 중 경기를 다른 서버 프로세스가 복구·정산하지 못하게 한다. */
final class ServerDatabaseLock implements AutoCloseable {
    private final FileChannel channel;
    private final FileLock lock;

    ServerDatabaseLock(Path database) throws IOException {
        IdentityStorage.privateDirectory(database.getParent());
        Path path = database.resolveSibling(database.getFileName() + ".server.lock");
        channel = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            IdentityStorage.privateFile(path);
            lock = channel.tryLock();
            if (lock == null) { throw new IOException("Account database is already used by a server"); }
        } catch (IOException | OverlappingFileLockException e) {
            try { channel.close(); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            throw new IOException("Cannot acquire account database server lock", e);
        }
    }

    void requireHeld() {
        if (!lock.isValid()) { throw new IllegalStateException("Account database server lock lost"); }
    }

    @Override public void close() throws IOException { channel.close(); }
}
