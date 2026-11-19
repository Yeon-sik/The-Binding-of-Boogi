# 실행 방법

저장소 루트의 PowerShell에서 실행한다. 소스 빌드에는 `java`, `javac`, `keytool`을 포함한 JDK 21 이상이 필요하다.

## 로컬 개발

서버와 클라이언트는 별도 터미널에서 실행한다.

```powershell
.\FinalGame\run.ps1 -Mode server
```

서버 로그의 `SERVER_FINGERPRINT=` 뒤 64자리 SHA-256 지문을 확인한다. 클라이언트 터미널에 한 번 설정한 뒤 실행한다.

```powershell
$env:NETWORK_GAME_SERVER_FINGERPRINT = '<서버의 64자리 지문>'
.\FinalGame\run.ps1 -Mode client
# 같은 환경에서 한 번 더 실행하면 독립적인 두 번째 플레이어로 접속한다.
```

기본 주소는 `127.0.0.1:5000`, 기본 GUI와 서버는 **v8**이다. 첫 화면에서 회원가입하거나 로그인하면 설정된 서버에 연결한다. 로그인 화면의 **설정**에서 주소와 포트를 확인할 수 있다. 로그인 후 메인에서 **방 만들기**나 **방 참가**를 선택한다. 두 창에서 서로 다른 계정으로 같은 방에 들어가 준비하면 랜덤 던전이 시작된다. 방을 만들면 생성자가 자동 입장한다. WASD로 이동하고 방향키로 공격한다. 생성 방은 마지막 참가자가 나가면 제거된다.

계정과 경기 골드는 서버 데이터 폴더의 `accounts/accounts.db`에 저장된다. 서버를 다시 실행해도 같은 계정으로 로그인할 수 있다. 서버에 연결하려면 확인된 인증서 지문을 설정한다.

| 값 | 환경변수 | JVM property | 기본값 |
|---|---|---|---|
| 클라이언트 host | `NETWORK_GAME_HOST` | `networkgame.host` | `127.0.0.1` |
| 클라이언트 외부 port | `NETWORK_GAME_PORT` | `networkgame.port` | `5000` |
| 인증서 SHA-256 지문 | `NETWORK_GAME_SERVER_FINGERPRINT` | `networkgame.fingerprint` | 없음; 필수 |
| 서버 내부 listen port | `PORT` | `networkgame.listenPort` | `5000` |
| 서버 프로토콜 | `NETWORK_GAME_PROTOCOL_VERSION` | `networkgame.protocolVersion` | `8` |
| 서버 데이터 상위 폴더 | `NETWORK_GAME_DATA_DIR` | `networkgame.dataDir` | 사용자 홈의 `.network-game` |
| 서버 identity 폴더 | `NETWORK_GAME_IDENTITY_DIR` | `networkgame.identityDir` | 데이터 폴더의 `server-identity` |
| 운영 identity 확인값 | `NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY` | 없음 | 로컬 false; Railway는 true 필수 |

중앙 기본값은 `ConnectionSettings`에서 관리한다. JVM property가 환경변수보다 우선하며 클라이언트의 명시한 CLI 인수가 최우선이다. **서버 포트는 `PORT` 환경변수가 항상 최우선**이다. `PORT`가 없을 때는 `--port` → JVM property → 기본 5000 순서로 사용한다. `run.ps1`의 GUI·서버는 기본 v8이다. 콘솔 모드는 v5 전용이다. `PORT`가 설정된 터미널에서 로컬 포트를 바꾸려면 그 환경변수를 수정하거나 제거한다.

로컬 개발에서는 운영 확인값을 설정할 필요가 없으며 사용자 홈이나 테스트용 디렉터리를 사용할 수 있다. `NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY=true`를 지정하면 identity는 `/data/server-identity`만 허용하고 서버는 `0.0.0.0`으로 실행한다. Railway 환경에서는 이 값이 필수이며 오타·누락·잘못된 경로는 시작 실패로 처리한다. Docker 시작 스크립트는 실제 `/data` 마운트가 있는지 검사한다. 자세한 운영 절차는 [RAILWAY.md](RAILWAY.md)를 따른다.

```powershell
.\FinalGame\run.ps1 -Mode client -ServerHost '<host>.proxy.rlwy.net' -Port 12345 -ServerFingerprint '<지문>'
.\FinalGame\run.ps1 -Mode console  # 동일한 환경변수 설정 사용
.\FinalGame\run.ps1 -Mode server -IdentityDirectory 'C:\game-data\server-identity'
```

서버 종료는 `Ctrl+C` 또는 서버 콘솔의 `quit`다. JDK 탐색 실패 시 `-JdkHome '<JDK 경로>'`를 지정한다. LAN 개발 시 서버에는 실제 내부 IP의 `-BindAddress`, 클라이언트에는 같은 IP의 `-ServerHost`를 지정하고 서버 지문은 동일하게 설정한다.

## v7과 v5 실행

```powershell
.\FinalGame\run.ps1 -Mode server -ProtocolVersion 7
.\FinalGame\run.ps1 -Mode client -ProtocolVersion 7 -ServerFingerprint '<서버의 64자리 지문>'
# 기존 3웨이브 게임은 양쪽 모두 v5로 실행한다.
.\FinalGame\run.ps1 -Mode server -ProtocolVersion 5
.\FinalGame\run.ps1 -Mode client -ProtocolVersion 5 -ServerFingerprint '<서버의 64자리 지문>'
```

서버 로그의 `PROTOCOL_VERSION`에 맞는 클라이언트로 접속한다. v7 규칙은 `mvp-gold-1`, v8 규칙은 `mvp-random-rooms-gold-1`이다. 서버 실행과 패키징 스크립트는 처음 사용할 때 SQLite JDBC를 내려받아 해시를 검증한다. Eclipse에서 v7 또는 v8 `networkgame.server.GameServer`를 직접 실행하려면 `FinalGame/build/dependencies/sqlite-jdbc.jar`를 클래스패스에 추가한다. v7 서버와 GUI의 직접 실행 옵션은 각각 `-Dnetworkgame.protocolVersion=7`, `networkgame.client.GameClient --v7`이다. v5에는 각각 `-Dnetworkgame.protocolVersion=5`, `networkgame.client.GameClient --legacy`를 사용한다.

## Windows 배포본

패키징에는 `java`, `javac`, `jar`, `jpackage`, `keytool`을 포함한 Windows용 JDK 21 이상이 필요하다. 저장소 루트에서 PowerShell 7로 실행한다. `pwsh.exe`를 찾지 못하면 PowerShell 7 설치와 PATH를 확인한다. 아래 `-ExecutionPolicy Bypass`는 해당 패키징 프로세스에만 적용된다.

```powershell
pwsh.exe -NoProfile -ExecutionPolicy Bypass -File .\FinalGame\package.ps1 -Railway -Zip -ProtocolVersion 8
```

Railway 접속 정보는 명령행의 `-ServerHost`, `-Port`, `-ServerFingerprint`, `FinalGame/.env.railway.ps1`, 환경변수 순으로 읽는다. `-Railway`를 사용하려면 TCP Proxy 호스트·외부 포트·인증서 지문이 모두 필요하다. 아래 예시의 값을 운영 서버의 실제 값으로 바꾼다. [Railway 접속 정보 확인](RAILWAY.md#windows-클라이언트-릴리스)

```powershell
pwsh.exe -NoProfile -ExecutionPolicy Bypass -File .\FinalGame\package.ps1 `
  -Railway -Zip -ProtocolVersion 8 -ServerHost '<host>.proxy.rlwy.net' -Port 12345 `
  -ServerFingerprint '<64자리 SHA-256 지문>'
```

v7 또는 v5에 맞추려면 `-ProtocolVersion 7` 또는 `-ProtocolVersion 5`를 지정한다. 내장된 접속 정보는 실행 PC의 환경변수보다 우선한다. 실행 PC의 환경변수를 사용하려면 `-Railway`와 접속 옵션을 생략한다. 주소와 포트는 로그인 화면의 설정에서 바꿀 수 있다. 서버 인증서가 교체되면 새 지문으로 ZIP을 다시 빌드한다.

### GitHub Releases에 올리기

1. 빌드 로그의 `Distribution:` 경로에서 `GameClient.zip`을 찾는다.
2. ZIP을 풀고 `GameClient.exe`로 Railway 접속과 로그인을 확인한다.
3. 저장소의 **Releases → Draft a new release**에서 빌드한 소스와 같은 커밋의 태그를 선택하거나 생성한다. 제목에 버전과 Windows 지원 범위를 적는다. [GitHub 릴리스 안내](https://docs.github.com/en/repositories/releasing-projects-on-github/managing-releases-in-a-repository)
4. `GameClient.zip`을 첨부하고 게시한다. 참가자는 릴리스의 **Assets**에서 ZIP을 내려받아 전체 압축을 푼 뒤 `GameClient.exe`를 실행한다. ZIP에는 `app/`, `runtime/`, 라이선스 파일이 들어 있다.

로컬 서버용 배포본은 `-Railway`와 접속 옵션 없이 생성한다. `GameServer/GameServer.exe`를 실행해 포트와 지문을 확인하고 해당 값으로 클라이언트를 연결한다. 서버 콘솔의 `quit`로 종료한다.

## 인증서와 프로토콜

기본 v8 접속은 TCP → TLS 1.3 및 서버 인증서 지문 검증 → `HELLO|8` → `WELCOME|8|<sessionId>` → 회원가입·로그인 → 방 선택 → 대기실 순서다. v7과 v5도 같은 버전의 서버와 클라이언트를 사용한다. 첫 프레임의 버전이 서버와 다르면 `ERROR|PROTOCOL_MISMATCH`를 받은 뒤 연결이 종료된다.

인증서는 최초 한 번 생성하며 같은 identity 폴더에서는 재시작 후에도 지문이 같다. `server.p12`와 `server.password`를 함께 보호·백업한다. POSIX에서는 디렉터리 0700/파일 0600, Windows에서는 실행 사용자 전용 ACL을 적용한다. 로그에는 공개 지문과 경로만 출력한다. 파일 손상·일부 누락·만료 시 자동 교체하지 않고 시작을 실패시킨다. 최초 생성 실패 시 운영자가 원인을 해결한 후 백업 복구 또는 명시적인 새 identity 초기화를 선택한다.

새 인증서 유효기간은 3650일이다. 만료 전에 인증서를 계획적으로 교체하고 새 지문을 신뢰할 경로로 다시 배포한다. 볼륨 또는 두 파일을 잃으면 기존 identity를 복원할 수 없다. 지문은 비밀은 아니지만 신뢰 기준이므로 서버 로그 등 인증된 운영 경로로 확인해야 한다.

v7과 v8은 회원가입·로그인과 중복 로그인 거절을 적용한다. TLS에서 서버 신원을 검증한다. 연결·요청 rate limit, 4096바이트 프레임 제한, 형식·문자 검증, 5초 handshake 기한, heartbeat, 최대 접속 제한을 적용한다.

| 조작 | 기능 |
|---|---|
| WASD | 이동. v8 던전에는 가속과 감속이 적용됨 |
| 방향키 ↑ ← ↓ → | 해당 방향으로 직선 연사, 동시에 누르면 마지막으로 누른 방향 우선 |
| 마우스 클릭 | 게임 화면의 키보드 포커스 선택 |
| 골드에 접촉 | v7·v8에서 살아 있는 플레이어가 자동 획득 |
| E | v5에서 근처 회복 아이템 획득 |

## 검증

```powershell
.\FinalGame\test\run-lobby.ps1
.\FinalGame\test\run-auth.ps1
.\FinalGame\test\run-room.ps1
.\FinalGame\test\run-weekly.ps1
.\FinalGame\test\run-settlement.ps1
.\FinalGame\test\run-m0.ps1
.\FinalGame\test\run-mvp-game.ps1
.\FinalGame\test\run-security.ps1
.\FinalGame\test\run-prototype.ps1
.\FinalGame\test\run-presentation.ps1
.\FinalGame\test\run-player-animation.ps1
```

`run-lobby.ps1`은 로컬 TLS에서 실제 Swing 로그인·대기실·유휴 연결과 v8 랜덤방 화면을 검사한다. `-Headless`는 창 없이 같은 컨트롤을 검사한다. `-Preview`는 최소 크기 대기실과 로그인·목록 창을 유지하며 출력 폴더에 `close-preview` 파일을 만들면 종료한다.

보안 테스트는 실제 localhost TLS, 인증서 영속성, 잘못된 지문·버전, 입력 제한, 정지 연결, 동시 접속 상한, 두 Swing 클라이언트 및 30초 이상 유휴 heartbeat를 검사한다. 같은 스크립트에서 자식 JVM으로 기본 v8 서버와 `PORT` 우선순위·실제 listen 포트, 운영 설정 오류 시 파일 생성 전 실패도 검증한다. 기존 게임 테스트는 v5 전투·아이템·3웨이브 승패·원장·재접속·GUI를 검사한다. `test/smoke-packaged.py`는 `-ProtocolVersion 5`로 생성한 기존 v5 배포본 전용이다. 외부 Railway 연결은 [RAILWAY.md](RAILWAY.md)를 따른다.

## v5 조작과 호환성

v5 서버는 틱 사이에 눌렀다 뗀 이동 방향을 한 번 보관한다. 축 방향 1틱 최대 이동은 16px이다. 한 틱 안의 여러 방향은 마지막 입력으로 합친다.

공격은 방향키로 한다. 마지막에 누른 방향키를 떼면 아직 누르고 있는 이전 방향으로 돌아간다. `ATTACK|P<n>|dx|dy`의 방향은 상하좌우 중 하나이며, 총구 위치와 발사 간격은 서버가 정한다.

## Railway 클라이언트 실행

`FinalGame/.env.railway.ps1`에 아래 값을 실제 운영 설정으로 작성한다. 이 파일은 Git에서 제외되며 각 PC에서 별도로 설정한다. 지문은 Railway 시작 로그에서 확인한다.

```powershell
$env:NETWORK_GAME_HOST = '<host>.proxy.rlwy.net'
$env:NETWORK_GAME_PORT = '<external-port>'
$env:NETWORK_GAME_SERVER_FINGERPRINT = '<64자리 SHA-256 지문>'
```

저장소 루트에서 Railway 서버 버전에 맞는 명령으로 클라이언트만 실행한다.

```powershell
.\FinalGame\run-railway-client.ps1 -ProtocolVersion 8
# v7 서버에 접속할 때
.\FinalGame\run-railway-client.ps1 -ProtocolVersion 7
```

현재 기본 서버는 v8이다. `run-railway-client.ps1`의 옵션 생략 시 동작은 기존 v7 서버용이므로, v8에 연결할 때는 위 예시처럼 버전을 지정한다. 이미 환경변수 세 개가 설정되어 있으면 로컬 설정 파일 없이도 실행할 수 있다. 로컬 설정 파일이 있으면 그 값을 우선 적용한다.
