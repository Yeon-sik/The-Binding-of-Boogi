import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class DeviceRegistry implements AutoCloseable { // 호스트가 승인한 공개키 목록의 영구 저장과 단일 작성자 보장
    private final Path file; // 승인 목록 저장 파일
    private final FileChannel channel; // 다른 서버·관리 프로세스와의 동시 쓰기 방지
    private final FileLock lock; // 이 인스턴스 수명 동안 유지하는 잠금
    private final Map<String, DeviceRegistration> devices = new LinkedHashMap<>(); // 지문별 승인 기기

    public DeviceRegistry(Path directory) throws IOException { // 승인 목록 손상·중복 실행은 허용하지 않고 중단
        directory = directory.toAbsolutePath().normalize();
        DeviceStorage.privateDirectory(directory);
        file = directory.resolve("devices.txt");
        channel = FileChannel.open(directory.resolve("registry.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            lock = channel.tryLock();
            if (lock == null) { throw new IOException("같은 승인 저장소를 사용하는 서버가 이미 실행 중입니다."); }
            if (Files.exists(file)) {
                String[] lines = DeviceStorage.read(file, 65536).split("\n"); // 크기를 제한한 승인 목록
                if (lines.length == 0 || !lines[0].equals("NGREGISTRY1") || lines.length > 129) { throw new IOException("승인 목록 형식 오류"); }
                for (int i = 1; i < lines.length; i++) {
                    DeviceRegistration device = DeviceRegistration.parse(lines[i]); // 검증한 공개 등록 정보
                    if (devices.putIfAbsent(device.id(), device) != null) { throw new IOException("승인 목록에 중복 지문이 있습니다."); }
                }
            }
        } catch (IOException | IllegalArgumentException | OverlappingFileLockException e) {
            channel.close();
            throw new IOException("기기 승인 목록을 열 수 없습니다. 실행 중인 서버 또는 파일을 확인하세요.", e);
        }
    }

    public synchronized List<DeviceRegistration> list() { return List.copyOf(devices.values()); } // 승인 목록의 읽기 전용 사본
    public synchronized DeviceRegistration find(String id) { return devices.get(id); } // 등록된 공개키 조회

    public synchronized boolean replace(java.util.Collection<DeviceRegistration> approved) throws IOException { // 폴더를 단일 기준으로 승인 목록 전체 교체
        Map<String, DeviceRegistration> updated = new LinkedHashMap<>(); // 이번 검사의 승인 결과
        for (DeviceRegistration device : approved) { updated.put(device.id(), device); }
        if (updated.size() > 128) { throw new IOException("기기는 최대 128개까지 승인할 수 있습니다."); }
        if (devices.equals(updated)) { return false; }
        save(updated); return true;
    }

    private void save(Map<String, DeviceRegistration> updated) throws IOException { // 완성한 목록을 디스크와 메모리에 순서대로 반영
        StringBuilder text = new StringBuilder("NGREGISTRY1\n"); // 저장할 버전과 등록 정보
        for (DeviceRegistration device : updated.values()) { text.append(device.encode()).append('\n'); }
        DeviceStorage.atomicWrite(file, text.toString());
        devices.clear(); devices.putAll(updated);
    }

    @Override
    public synchronized void close() throws IOException { // 목록 사용권 반환
        if (lock.isValid()) { lock.release(); }
        channel.close();
    }
}
