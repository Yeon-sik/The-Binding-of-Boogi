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

### 닉네임과 방 채팅

처음 로그인하면 닉네임을 정한다. 기존 계정도 같은 절차를 한 번 거친다. 설정의 **닉네임 변경**으로 이름을 바꿔도 태그와 기록은 유지된다. 닉네임 설정 화면이 없는 구버전은 클라이언트를 업데이트한다.

한 방에서 참가자 2명과 관전자 최대 4명이 함께할 수 있다. 대기실의 **대화** 버튼이나 경기 중 **Enter**로 입력한다.

| 입력 | 동작 |
|---|---|
| 일반 메시지 | 같은 방의 같은 역할끼리만 전달한다. 동명이인이 있으면 채팅 이름에 태그를 붙인다. |
| `list`, `/list` | 요청자에게만 현재 접속한 사람의 서버 자리 번호, 닉네임, 고유 태그, 누적 스테이지 클리어 횟수를 보여 준다. |
| `/w #A12BC345 안녕`, `/w P2 안녕`, `/귓 S1 안녕` | 같은 방 안에서 역할을 넘어 두 사람만 대화한다. 말풍선에는 표시하지 않는다. |

경기 중 명단에서 상대를 클릭하면 태그가 자동 입력된다. Esc로 명단을 닫는다. 각 방에서 참가자는 P1~P2, 관전자는 S1~S4 중 가장 낮은 빈 번호를 받는다. 다른 사람의 번호는 유지된다. 경기 도중 연결이 끊겨 재접속을 기다리는 자리는 유예가 끝날 때까지 예약된다. 재접속 대기자는 다시 연결되면 명단에 나타난다. 스테이지 클리어는 저장된 경기별 실제 클리어 이벤트를 합산하며, 진행 중인 경기도 마지막 저장 시점까지 반영한다.

계정과 업적은 서버 데이터 폴더의 `accounts/accounts.db`에 저장된다. 던전 상점방에서 `E`를 누르면 경기 골드 10개로 회복 포션 1개를 산다. 전투 중 `Q`를 누르면 포션 1개로 체력을 최대 3 HP(1.5칸) 회복한다. 기본 체력은 6 HP(3칸)이고, 맞을 때마다 반 칸인 1 HP를 잃는다. 체력이 가득 차면 포션을 보관하며, 남은 포션은 경기 종료 시 사라진다. 서버를 다시 실행해도 같은 계정으로 로그인할 수 있다. 서버에 연결하려면 확인된 인증서 지문을 설정한다.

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

## 서버 없는 방·보스 연습

```powershell
.\FinalGame\run-mvp-preview.ps1 -RoomTemplate STONE_COURT
.\FinalGame\run-mvp-preview.ps1 -Boss
.\FinalGame\run-mvp-preview.ps1 -Claude
.\FinalGame\run-mvp-preview.ps1 -Items
```

순서대로 석재 일반방, VS Code 보스방, 클로드 보스방을 바로 연다. `계속하기`를 누른 뒤 WASD로 이동하고 방향키로 공격한다. 옵션 없이 실행하면 랜덤 던전을 연습한다. [방 배치 작성](docs/ROOM_LAYOUTS.md), [VS Code 보스 패턴](docs/VSCODE_BOSS.md), [클로드 보스 패턴](docs/CLAUDE_BOSS.md)

`-Items`는 황금방에서 시작하는 아이템 연습이다. 가까운 내 보상에 `E`를 누르면 세 개 중 하나를 받는다. 상점에서도 `E`로 상품·포션을 사고, `Q`로 포션을 사용한다. 보유 아이템은 미니맵 아래에 표시한다.

실제 네트워크 아이템 모드는 서버와 클라이언트 모두 `-ProtocolVersion 9`로 실행한다. 기존 기본값 8은 그대로 유지한다. [20종 효과·획득·v9 설정](docs/ITEMS.md)

## v7과 v5 실행

```powershell
.\FinalGame\run.ps1 -Mode server -ProtocolVersion 7
.\FinalGame\run.ps1 -Mode client -ProtocolVersion 7 -ServerFingerprint '<서버의 64자리 지문>'
# 기존 3웨이브 게임은 양쪽 모두 v5로 실행한다.
.\FinalGame\run.ps1 -Mode server -ProtocolVersion 5
.\FinalGame\run.ps1 -Mode client -ProtocolVersion 5 -ServerFingerprint '<서버의 64자리 지문>'
```

서버 로그의 `PROTOCOL_VERSION`에 맞는 클라이언트로 접속한다. v7 규칙은 `mvp-gold-2`, v8 규칙은 `mvp-random-rooms-gold-2`이다. 서버 실행과 패키징 스크립트는 처음 사용할 때 SQLite JDBC를 내려받아 해시를 검증한다. Eclipse에서 v7 또는 v8 `GameServer`를 직접 실행하려면 `FinalGame/build/dependencies/sqlite-jdbc.jar`를 클래스패스에 추가한다. v7 서버와 GUI의 직접 실행 옵션은 각각 `-Dnetworkgame.protocolVersion=7`, `GameClient --v7`이다. v5에는 각각 `-Dnetworkgame.protocolVersion=5`, `GameClient --legacy`를 사용한다.

## Windows 배포본

Railway 접속용 실행 파일은 [Railway 클라이언트 설정](#railway-클라이언트-실행)의 주소, 외부 포트, 인증서 지문으로 생성한다.

```powershell
.\FinalGame\package.ps1 -Railway -Zip
```

명령행에서 지정한 `-ServerHost`, `-Port`, `-ServerFingerprint`가 우선하며, 그다음 `FinalGame/.env.railway.ps1`, 환경변수 순으로 읽는다. `-Railway`는 세 값이 모두 있어야 빌드를 시작한다. 접속 값을 직접 지정할 수도 있다.

```powershell
.\FinalGame\package.ps1 -Zip -ServerHost '<host>.proxy.rlwy.net' -Port 12345 -ServerFingerprint '<지문>'
```

참가자는 `FinalGame/dist/`의 새 폴더에서 `GameClient.zip`을 받아 전체 압축을 풀고 `GameClient.exe`를 더블클릭한다. Java 설치나 터미널 설정 없이 로그인한 뒤 방을 만들거나 참가할 수 있다. `app/`, `runtime/`과 라이선스 파일을 같은 폴더에 둔다.

접속 값은 클라이언트 런처의 JVM 옵션에 들어가며 수신 PC의 환경변수보다 우선한다. 수신 PC의 환경변수를 사용하려면 `-Railway`와 접속 옵션을 생략한다. 주소와 포트는 로그인 화면의 설정에서 변경할 수 있다. 인증서 지문이 바뀌면 확인된 새 지문으로 패키지를 다시 생성한다. 기본 생성물은 v8이다. v7이나 v5 서버에 맞추려면 `-ProtocolVersion 7` 또는 `-ProtocolVersion 5`를 지정한다.

로컬 서버는 `GameServer/GameServer.exe`를 더블클릭한다. 서버 콘솔에서 포트와 지문을 확인하고 `quit`로 종료한다. 기본 로컬 서버 identity는 사용자 홈에 저장된다. Railway에 접속할 참가자에게는 `GameClient.zip`만 전달하면 된다.

### 개발자 2인 테스트용 자동 업데이트

팀원은 [팀 공유용 GameClient.zip](downloads/dev-client/GameClient.zip)을 받아 각 Windows PC에 ZIP 전체를 푼다. Java 21 런타임과 현재 Railway 접속값이 포함되어 있다. 아래 명령은 새 개발용 패키지가 필요할 때 사용한다. 패키징할 때 `FinalGame/.env.railway.ps1`이나 환경변수에 Railway 외부 주소·포트·지문을 설정한다.

```powershell
.\FinalGame\package.ps1 -DevClient -Railway -Zip
```

각 PC에 GitHub CLI를 설치하고 저장소 읽기 권한이 있는 계정으로 `gh auth login`을 한 번 실행한다. 이후에는 압축을 푼 폴더의 `GameClient.exe`를 더블클릭한다. 준비 화면은 최신 버전 확인, 다운로드, 파일 검증, 게임 시작 단계를 표시한다. 전체 크기를 알 수 있으면 받은 바이트 비율에 맞춰 `다운로드 중 (47 %)`처럼 표시하고 막대를 채운다. 전체 크기를 알 수 없으면 `다운로드 중`과 움직이는 막대를 표시한다. 다운로드가 끝나면 `100 %`를 표시한 뒤 파일을 검증한다. 완료한 단계는 연두색, 최신 파일이 있어 생략한 단계는 짙은 회색이다. 오류가 발생하면 해당 단계와 원인이 빨간색으로 표시된다. 준비 화면을 닫으면 실행을 취소할 수 있다. 변경된 준비 화면을 보려면 새 ZIP을 풀어 실행한다. 기존 개발용 실행파일도 게임 내용은 계속 자동으로 받는다.

- `main`의 `Development client` 워크플로가 검사에 통과한 `game-client` JAR을 Actions 결과물로 올린다. 개발용 런처는 실행할 때 최신 성공 빌드를 확인한다. 같은 커밋이면 기존 파일을 사용한다.
- 런처는 다운로드한 JAR의 커밋과 SHA-256을 확인한 뒤 새 버전으로 전환한다. GitHub 인증이나 다운로드에 문제가 있으면 마지막으로 검증한 버전 또는 최초 동봉 버전으로 시작한다. `%LOCALAPPDATA%\NetworkGame\dev-client\last-update.txt`에서 업데이트 상태를 확인한다.
- 두 PC에서 같은 커밋인지 확인하고 같은 Railway 서버에 접속한다. 통신 규격을 바꾼 경우 해당 클라이언트와 호환되는 서버가 배포된 후에 접속한다. 커밋 전 화면 변경은 `run.ps1`과 `run-mvp-preview.ps1`로 확인한다.

### 클라이언트 버전

메인 로비와 방 대기실의 왼쪽 위에 `V0.1.1` 형식으로 클라이언트 버전을 표시한다. [GameClient.java](FinalGame/src/main/java/client/session/GameClient.java)의 `APP_VERSION`을 배포할 변경 묶음에 맞춰 갱신한다. 작은 수정은 마지막 자리를 올리고, 주요 기능이나 콘텐츠 추가는 가운데 자리를 올리면서 마지막 자리를 0으로 되돌린다. 첫 정식 배포는 `1.0.0`으로 지정한다. 같은 버전의 빌드끼리는 런처 로그의 커밋으로 구별한다.

### 정식 배포용 ZIP

Windows에서 발표용 클라이언트 ZIP만 직접 만들 수 있다.

```powershell
.\FinalGame\package.ps1 -ReleaseClient -Railway -Zip -AppVersion 1.0.1
```

저장소의 **Settings → Secrets and variables → Actions → Variables**에서 `NETWORK_GAME_HOST`, `NETWORK_GAME_PORT`, `NETWORK_GAME_SERVER_FINGERPRINT`를 설정한다. 세 값은 공개 클라이언트에 들어가는 접속 정보다. 개인 키나 계정 비밀번호를 넣지 않는다.

1. `GameClient.APP_VERSION`과 일치하는 `v1.0.0` 형식의 태그를 검증한 커밋에 푸시한다.
2. `Presentation client package` 워크플로에서 `presentation-client` 결과물을 내려받아 그 안의 `GameClient-Windows.zip`을 꺼낸다. 로컬에서 만들 때는 위 명령으로 생성된 `GameClient.zip`을 쓴다.
3. Windows에서 압축을 풀고 버전, 서버 연결과 두 클라이언트의 입장을 확인한다. 이 ZIP은 GitHub 로그인 없이 동봉된 게임 JAR의 SHA-256을 확인한 뒤 게임을 실행한다. 압축 해제가 불완전하거나 파일이 손상되면 게임을 열지 않고 다시 받으라는 안내를 표시한다.
4. ZIP 이름을 `The-Binding-of-Boogi-Windows-x64.zip`으로 맞춰 같은 태그의 정식 GitHub Release에 첨부하고 최신 릴리스로 지정한다. README의 고정 다운로드 주소는 이 파일명을 사용한다. 로그아웃 상태에서 링크를 열어 배포 파일과 SHA-256이 일치하는지 확인한다.

## 인증서와 프로토콜

기본 접속 흐름은 TCP → TLS 1.3 및 서버 인증서 pin 검증 → `HELLO|6` → `WELCOME|6|<sessionId>` → 회원가입·로그인 → 방 선택 → 대기실이다. 잘못된 첫 프레임/버전은 `ERROR|PROTOCOL_MISMATCH` 후 종료한다. v5와 호환되지 않으므로 서버와 클라이언트를 함께 업데이트한다.

인증서는 최초 한 번 생성하며 같은 identity 폴더에서는 재시작 후에도 지문이 같다. `server.p12`와 `server.password`를 함께 보호·백업한다. POSIX에서는 디렉터리 0700/파일 0600, Windows에서는 실행 사용자 전용 ACL을 적용한다. 로그에는 공개 지문과 경로만 출력한다. 파일 손상·일부 누락·만료 시 자동 교체하지 않고 시작을 실패시킨다. 최초 생성 실패 시 운영자가 원인을 해결한 후 백업 복구 또는 명시적인 새 identity 초기화를 선택한다.

새 인증서 유효기간은 3650일이다. 만료 전에 인증서를 계획적으로 교체하고 새 지문을 신뢰할 경로로 다시 배포한다. 볼륨 또는 두 파일을 잃으면 기존 identity를 복원할 수 없다. 지문은 비밀은 아니지만 신뢰 기준이므로 서버 로그 등 인증된 운영 경로로 확인해야 한다.

v7과 v8은 회원가입·로그인과 중복 로그인 거절을 적용한다. TLS에서 서버 신원을 검증한다. 연결·요청 rate limit, 4096바이트 프레임 제한, 형식·문자 검증, 5초 handshake 기한, heartbeat, 최대 접속 제한을 적용한다.

| 조작 | 기능 |
|---|---|
| WASD | 누르는 동안 이동, 짧은 입력도 최소 한 틱 반영 |
| 방향키 ↑ ← ↓ → | 해당 방향으로 직선 연사, 동시에 누르면 마지막으로 누른 방향 우선 |
| 마우스 클릭 | 게임 화면의 키보드 포커스 선택 |
| E | 근처 회복 아이템 획득 |

## 검증

```powershell
.\FinalGame\test\run-lobby.ps1
.\FinalGame\test\run-auth.ps1
.\FinalGame\test\run-room.ps1
.\FinalGame\test\run-weekly.ps1
.\FinalGame\test\run-security.ps1
.\FinalGame\test\run-prototype.ps1
.\FinalGame\test\run-presentation.ps1
```

`run-lobby.ps1`은 로컬 TLS에서 실제 Swing 로그인·대기실·유휴 연결과 v8 랜덤방 화면을 검사한다. `-Headless`는 창 없이 같은 컨트롤을 검사한다. `-Preview`는 최소 크기 대기실과 로그인·목록 창을 유지하며 출력 폴더에 `close-preview` 파일을 만들면 종료한다.

보안 테스트는 실제 localhost TLS, 인증서 영속성, 잘못된 지문·버전, 입력 제한, 정지 연결, 동시 접속 상한, 두 Swing 클라이언트 및 30초 이상 유휴 heartbeat를 검사한다. 같은 스크립트에서 자식 JVM으로 기본 v8 서버와 `PORT` 우선순위·실제 listen 포트, 운영 설정 오류 시 파일 생성 전 실패도 검증한다. 기존 게임 테스트는 v5 전투·아이템·3웨이브 승패·원장·재접속·GUI를 검사한다. `test/smoke-packaged.py`는 `-ProtocolVersion 5`로 생성한 기존 v5 배포본 전용이다. 외부 Railway 연결은 [RAILWAY.md](RAILWAY.md)를 따른다.

## 현재 입력 규칙과 호환성

- 지도는 기본적으로 오른쪽 위의 일반 미니맵으로 표시된다. Tab으로 일반 미니맵과 확대 지도를 오간다. M으로 지도를 숨기고, 다시 누르면 일반 미니맵이 표시된다. 확대 중에는 내 이동·공격 입력이 멈추고 협동 게임은 계속 진행한다.
- 게임 HUD는 도트 시안의 플레이어 명판·등껍질 체력·골드·보스 체력바를 화면 위에 겹쳐 표시한다. 현재 방 이름과 문 상태는 전투 필드 하단에 한 줄로 표시한다. Enter로 팀 대화를 열고 전송하며 Esc로 미리보기에 돌아간다. 접기 버튼을 누르면 대화 목록을 숨기고, `+ 팀 대화` 또는 Enter로 다시 펼친다. 펼친 상태에서 휠로 최근 7개 기록을 확인할 수 있다. 입력 중에는 내 이동·공격·지도 전환을 막는다.
- 던전에서 보스를 처치해도 다른 방을 계속 탐험할 수 있다. 보스방 오른쪽 아래에 나타나는 계단 근처에서 `E`를 누르면 팀 전체가 다음 스테이지로 이동한다. 마지막 스테이지에서 `[E] 탐험 완료` 출구를 사용하면 클리어된다.
- 서버는 틱 사이에 눌렀다 뗀 이동 방향을 한 번 보관한다. 최소 이동은 한 틱(축 방향 16px)이다.
  입력을 여러 번 보내도 틱당 이동 상한은 그대로이며, 한 틱 안의 여러 방향은 마지막 방향으로 합친다.
  눌린 시간을 정밀 적분하는 방식은 아니다. 다음 단계에서 더 작은 이동이 필요하면 시간 기반 처리를 별도로 도입한다.
- 이동은 WASD, 공격은 방향키로 분리한다. 마지막 방향키를 떼면 아직 누르고 있는 이전 방향으로 돌아간다. 모든 방향키를 떼면 공격 방향을 유지하고, 이동을 새로 시작하거나 이동 방향을 바꾸면 그쪽을 본다.
  모두 떼면 발사가 멈춘다. Space, 마우스 조준, 가까운 몬스터 자동 조준과 자동 발사 버튼은 제거했다.
- `ATTACK|P<n>|dx|dy`는 `(1,0)`, `(-1,0)`, `(0,1)`, `(0,-1)`만 허용한다.
  총구 위치와 발사 간격은 서버가 정하고, 발사된 탄환은 몬스터나 플레이어가 움직여도 방향을 바꾸지 않는다.
- **프로토콜 v5: 2.2 클라이언트와 서버를 함께 교체해야 한다.** 2.1 이하 v4 서버와 호환되지 않는다.
  서버에 `GameProtocol`, `GameServer`, `MovementInput`, `GameWorld` 변경을 포함한 전체 소스를 배포한다.
  endpoint와 인증서 지문은 기존 identity를 보존하면 그대로 사용한다. 로컬 빌드는 Railway 배포를 수행하지 않는다.

## Railway 클라이언트 실행

`FinalGame/.env.railway.ps1`에 아래 값을 실제 운영 설정으로 작성한다. 이 파일은 Git에서 제외되며 각 PC에서 별도로 설정한다. 지문은 Railway 시작 로그에서 확인한다.

```powershell
$env:NETWORK_GAME_HOST = '<host>.proxy.rlwy.net'
$env:NETWORK_GAME_PORT = '<external-port>'
$env:NETWORK_GAME_SERVER_FINGERPRINT = '<64자리 SHA-256 지문>'
```

저장소 루트에서 Railway 서버 버전에 맞는 명령으로 클라이언트만 실행한다.

```powershell
.\FinalGame\run-railway-client.ps1
.\FinalGame\run-railway-client.ps1 -ProtocolVersion 8
```

첫 명령은 기존 v7 서버에 접속한다. 랜덤 던전을 배포한 v8 서버에는 두 번째 명령을 사용한다. 이미 환경변수 세 개가 설정되어 있으면 로컬 설정 파일 없이도 실행할 수 있다. 로컬 설정 파일이 있으면 그 값을 우선 적용한다.
