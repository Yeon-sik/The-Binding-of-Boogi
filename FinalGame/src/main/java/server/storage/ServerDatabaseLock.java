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

    // 같은 계정 DB를 여러 서버가 쓰지 않도록 잠금 파일을 연다.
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

    // 서버가 계정 DB 잠금을 계속 보유하는지 확인한다.
    void requireHeld() {
        if (!lock.isValid()) { throw new IllegalStateException("Account database server lock lost"); }
    }

    // 잠금 채널을 닫아 계정 DB 사용권을 반환한다.
    @Override public void close() throws IOException { channel.close(); }
}
