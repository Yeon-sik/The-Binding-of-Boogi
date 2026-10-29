# 실행 방법

명령은 저장소 루트의 PowerShell에서 실행한다. 소스 실행·배포 생성에는 `java`, `javac`, `keytool`을 포함한 JDK 21 이상이 필요하다. 배포 생성에는 `jar`, `jpackage`도 필요하다.

## 소스에서 실행

서버와 각 클라이언트를 서로 다른 터미널에서 실행한다.

```powershell
# 서버
.\FinalGame\run.ps1 -Mode server

# 클라이언트: 별도 터미널에서 실행; 두 명 테스트는 두 번 실행
.\FinalGame\run.ps1 -Mode client
```

JDK 자동 탐색이 실패하면 각 명령에 `-JdkHome '<JDK 설치 경로>'`를 추가한다. 실행할 때 현재 소스를 컴파일하고 `FinalGame/build/`에 저장한다.

## 기기 등록과 같은 PC 접속

1. 클라이언트에서 **기기 등록 정보 내보내기**를 눌러 `.ngdevice` 파일을 저장한다.
2. 서버의 승인 폴더에 해당 파일을 넣는다. 소스 실행은 `FinalGame/approved-devices/`, 배포 EXE는 `GameServer.exe` 옆 `approved-devices/`다.
3. 클라이언트에 서버 `127.0.0.1`, 포트 `5000`, 서버 창의 `JOIN_CODE=` 뒤 값 전체를 입력하고 **접속**한다.
4. 두 번째 클라이언트에도 같은 정보를 넣는다. 두 창에서 각각 **준비 / 다시 시작**을 누르면 게임이 시작한다.

등록 파일은 서버 실행 전이나 실행 중에 넣을 수 있다. 시작 시와 실행 중 약 1초마다 반영한다. 파일을 빼면 해당 기기의 모든 연결이 종료된다. 같은 키 파일의 복사본이 여러 개면 전부 제거해야 해제된다. 잘못된 파일은 승인하지 않는다.

같은 PC·같은 Windows 사용자의 여러 창은 기기 등록을 한 번만 한다. 다른 PC는 각자 내보낸 파일을 서버에 전달한다. 서버를 다시 실행하면 접속 코드가 바뀐다. 같은 PC 접속에는 방화벽 예외가 필요 없다.

| 조작 | 기능 |
|---|---|
| WASD / 방향키 | 이동 |
| 마우스 누르기 | 조준·연사 |
| Space 누르기 | 가까운 적 자동 조준·발사 |
| E | 근처 회복 아이템 획득 |

서버 종료는 `Ctrl+C` 또는 서버 콘솔의 `quit`다. 표준 출력은 실제 콘솔의 인코딩을 따르고 파일·파이프 출력은 UTF-8을 사용한다.

## 같은 공유기의 다른 PC

서버 PC에 할당된 내부 IP로 연다. 아래 예시 IP는 실제 주소로 바꾼다.

```powershell
.\FinalGame\run.ps1 -Mode server -BindAddress 192.168.0.10 -Port 5000
.\FinalGame\run.ps1 -Mode client -ServerHost 192.168.0.10 -Port 5000
```

서버 PC의 클라이언트도 같은 내부 IP를 입력한다. 방화벽이 차단하면 서버 프로그램·TCP 포트·참가자 IP 범위만 허용한다. 방화벽 전체 해제나 공유기 DMZ는 사용하지 않는다.

다른 인터넷망에서 IP·포트로 연결하려면 공유기의 TCP 포트 전달과 서버 방화벽 설정이 필요하고 클라이언트는 서버 측 공인 IP를 사용한다. CGNAT·기관망 정책에 따라 직접 접속이 불가능할 수 있다. 앱은 네트워크 설정을 자동 변경하지 않으며 외부 인터넷 접속 성공을 보장하지 않는다.

## Windows 실행 파일 만들기·전달

```powershell
.\FinalGame\package.ps1 -Zip
```

필요하면 `-JdkHome '<JDK 경로>' -RuntimeHome '<Java 런타임 경로>'`를 지정한다. 출력은 `FinalGame/dist/`의 새 하위 폴더다. 유료 설치 도구나 서버 서비스를 사용하지 않는다.

생성된 `GameServer.zip`과 `GameClient.zip`을 전달하고 **각 폴더 전체**를 풀어 사용한다. `app/`, `runtime/`, 런타임 라이선스 파일을 유지한다. 받는 PC에 Java를 따로 설치할 필요가 없다.

- 호스트는 `GameServer/GameServer.exe`, 참가자는 `GameClient/GameClient.exe`를 실행한다.
- 같은 PC 접속·기기 등록은 위 절차와 같다. 배포 서버의 LAN 실행은 `GameServer.exe --bind <서버 내부 IP> --port 5000`을 사용한다.
- 새 서버 폴더로 교체할 때 기존 `approved-devices` 폴더도 복사한다.

## 키 보관과 공유 범위

클라이언트 비밀키는 기본적으로 `%LOCALAPPDATA%\NetworkGame\client\identity.key`에 저장된다. **공개 `.ngdevice` 파일만 전달**하고 비밀키는 공유하지 않는다. 키를 잃으면 새 등록 파일을 받아 승인 폴더의 이전 파일을 교체한다. 키가 복사되면 다른 PC도 같은 기기로 인증될 수 있다.

Git에는 소스·실행 스크립트·현재 테스트·안내 문서만 공유한다. `build/`, `dist/`, 기기 키·승인 파일은 올리지 않는다. 실행 안내와 프로젝트 구조는 [README.md](README.md)를 함께 본다.
