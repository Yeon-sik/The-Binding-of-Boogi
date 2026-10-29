import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class DeviceFolder implements AutoCloseable { // 지정 폴더의 공개 등록 파일을 서버 승인 목록과 동기화
    private final GameServer server; // 승인 교체와 연결 해제를 담당하는 서버
    private final Path directory; // 바로 아래 .ngdevice 파일만 읽는 호스트 전용 폴더
    private final ScheduledExecutorService watcher = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "DeviceFolderScan"); // 파일 변경을 확인하는 전용 Thread
        thread.setDaemon(true); return thread;
    });
    private Set<String> previousWarnings = Set.of(); // 같은 잘못된 파일의 반복 로그 방지

    public DeviceFolder(GameServer server, Path directory) throws IOException { // 접속 수락 전에 승인 목록을 확정하고 주기 검사 시작
        this.server = server;
        this.directory = directory.toAbsolutePath().normalize();
        DeviceStorage.privateDirectory(this.directory);
        try { refresh(); }
        catch (IOException | RuntimeException e) { watcher.shutdownNow(); throw e; }
        watcher.scheduleWithFixedDelay(() -> {
            try { refresh(); }
            catch (IOException | RuntimeException e) {
                System.err.println("기기 승인 목록을 반영할 수 없어 서버를 종료합니다: " + e.getClass().getSimpleName());
                server.close(); watcher.shutdown();
            }
        }, 1, 1, TimeUnit.SECONDS);
    }

    public static Path defaultDirectory() throws IOException { // 작업 디렉터리와 무관하게 배포 EXE 옆의 폴더 선택
        String override = System.getProperty("networkgame.approvedDevicesDir"); // 소스 실행·시험의 승인 폴더
        if (override != null && !override.isBlank()) { return Path.of(override).toAbsolutePath().normalize(); }
        String executable = System.getProperty("jpackage.app-path"); // 런처가 전달한 실제 EXE 경로
        if (executable != null && !executable.isBlank()) { return Path.of(executable).toAbsolutePath().getParent().resolve("approved-devices"); }
        try {
            Path source = Path.of(DeviceFolder.class.getProtectionDomain().getCodeSource().getLocation().toURI()); // 일반 JAR 실행 위치
            if (Files.isRegularFile(source)) {
                Path parent = source.getParent(); // JAR가 든 폴더
                return (parent.getFileName().toString().equals("app") ? parent.getParent() : parent).resolve("approved-devices");
            }
        } catch (java.net.URISyntaxException | SecurityException e) { throw new IOException("서버 실행 경로를 확인할 수 없습니다.", e); }
        return Path.of("FinalGame", "approved-devices").toAbsolutePath().normalize();
    }

    public Path directory() { return directory; } // 서버 창에 표시할 실제 폴더

    synchronized void refresh() throws IOException { // 현재 유효 파일만 승인; 삭제·손상된 키는 해제
        Map<String, DeviceRegistration> approved = new LinkedHashMap<>(); // 중복 공개키를 합친 새 승인 목록
        Set<String> warnings = new LinkedHashSet<>(); // 이번 검사에서 확인한 문제
        try {
            if (Files.isSymbolicLink(directory)) { throw new IOException("승인 폴더에 심볼릭 링크를 사용할 수 없습니다."); }
            List<Path> files = new ArrayList<>(); // 크기를 제한한 바로 아래 파일 목록
            try (var entries = Files.newDirectoryStream(directory)) {
                int count = 0; // 검사할 디렉터리 항목 수
                for (Path file : entries) {
                    if (++count > 256) { throw new IOException("승인 폴더는 최대 256개 항목까지 검사합니다."); }
                    if (file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".ngdevice")) { files.add(file); }
                }
            }
            files.sort(Comparator.comparing(file -> file.getFileName().toString()));
            for (Path file : files) {
                try {
                    DeviceRegistration device = DeviceRegistration.read(file); // 이름·키·크기·인코딩을 검증한 공개 파일
                    approved.putIfAbsent(device.id(), device);
                } catch (IOException | IllegalArgumentException e) {
                    warnings.add("승인 제외: " + file.getFileName() + " (" + e.getMessage() + ")");
                }
            }
            if (approved.size() > 128) { throw new IOException("서로 다른 기기는 최대 128개까지 승인할 수 있습니다."); }
        } catch (IOException e) {
            approved.clear();
            warnings.add("승인 폴더를 읽을 수 없어 모든 기기를 차단합니다: " + e.getMessage());
        }
        if (server.replaceRegisteredDevices(approved.values())) { System.out.println("DEVICE_FOLDER_UPDATED=" + approved.size()); }
        if (!warnings.equals(previousWarnings)) {
            for (String warning : warnings) { System.err.println(warning); }
            previousWarnings = Set.copyOf(warnings);
        }
    }

    @Override public void close() { watcher.shutdownNow(); } // 서버 종료 후 승인 목록 검사 중단
}
