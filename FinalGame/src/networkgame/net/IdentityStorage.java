package networkgame.net;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.List;

// TLS 인증서 저장소와 비밀번호 파일을 서버 실행 계정의 접근 권한으로 보호하는 도구다.
public final class IdentityStorage { // 서버 TLS identity의 사용자 전용 파일 권한
    private IdentityStorage() { } // 저장 도우미 생성 방지

    // 운영체제에 따라 POSIX 파일 권한 또는 Windows 접근 제어 목록을 적용한다.
    public static void privateFile(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Identity must be a regular file: " + file.getFileName());
        }
        AclFileAttributeView acl = Files.getFileAttributeView(file, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (acl != null) {
            var owner = file.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(System.getProperty("user.name"));
            acl.setAcl(List.of(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(owner)
                    .setPermissions(EnumSet.allOf(AclEntryPermission.class)).build()));
        } else if (Files.getFileAttributeView(file, java.nio.file.attribute.PosixFileAttributeView.class) != null) {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        } else { throw new IOException("Cannot secure identity file permissions"); }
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

}
