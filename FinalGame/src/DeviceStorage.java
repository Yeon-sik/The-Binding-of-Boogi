import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.List;

public final class DeviceStorage { // 기기 키와 서버 승인 목록의 제한된 로컬 저장
    private DeviceStorage() { } // 저장 도우미 생성 방지

    public static Path root() { // 배포 폴더와 독립적인 사용자별 저장 위치
        String override = System.getProperty("networkgame.dataDir", System.getenv("NETWORK_GAME_DATA_DIR")); // 시험·휴대용 저장 위치
        if (override != null && !override.isBlank()) { return Path.of(override).toAbsolutePath().normalize(); }
        String local = System.getenv("LOCALAPPDATA"); // Windows 사용자 전용 데이터 경로
        return local == null ? Path.of(System.getProperty("user.home"), ".network-game") : Path.of(local, "NetworkGame");
    }

    public static void privateDirectory(Path directory) throws IOException { // 현재 사용자만 접근할 앱 전용 디렉터리 준비
        Files.createDirectories(directory);
        if (Files.isSymbolicLink(directory)) { throw new IOException("저장 폴더에 심볼릭 링크를 사용할 수 없습니다."); }
        AclFileAttributeView acl = Files.getFileAttributeView(directory, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS); // Windows 접근 제어
        if (acl != null) {
            var owner = directory.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(System.getProperty("user.name")); // 현재 실행 사용자
            acl.setAcl(List.of(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(owner)
                    .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                    .setFlags(java.nio.file.attribute.AclEntryFlag.FILE_INHERIT, java.nio.file.attribute.AclEntryFlag.DIRECTORY_INHERIT).build()));
        } else if (Files.getFileAttributeView(directory, java.nio.file.attribute.PosixFileAttributeView.class) != null) {
            Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------"));
        } else { throw new IOException("저장 폴더의 사용자 접근 권한을 설정할 수 없습니다."); }
    }

    public static String read(Path file, int maximum) throws IOException { // 비정상 크기·인코딩·링크 파일 거절
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("일반 파일이 필요합니다."); }
        byte[] bytes; // 크기를 제한하여 읽은 내용
        try (var input = Files.newInputStream(file)) { bytes = input.readNBytes(maximum + 1); }
        if (bytes.length > maximum) { throw new IOException("파일 크기 제한을 초과했습니다."); }
        return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
    }

    public static void atomicWrite(Path file, String content) throws IOException { // 같은 폴더에서 완성한 내용을 원자적으로 교체
        Path temp = Files.createTempFile(file.getParent(), ".device-", ".tmp"); // 앱 전용 폴더 안의 임시 파일
        try {
            Files.writeString(temp, content, StandardCharsets.UTF_8);
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp); }
    }
}
