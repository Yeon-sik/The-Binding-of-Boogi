# The Binding of Boogi

**[Windows 64비트 게임 다운로드](https://github.com/Yeon-sik/The-Binding-of-Boogi/releases/latest/download/The-Binding-of-Boogi-Windows-x64.zip)** · [릴리스 노트](https://github.com/Yeon-sik/The-Binding-of-Boogi/releases/latest)

두 명이 함께 무작위 던전을 탐험하고 두 스테이지의 보스를 쓰러뜨리는 온라인 협동 게임입니다. Java와 서버 연결 설정이 포함돼 있어 GitHub 계정이나 별도 설치가 필요 없습니다.

## 처음 플레이할 때

1. 두 사람 모두 위 ZIP을 내려받아 새 폴더에 **압축을 모두 풀고** `GameClient` 폴더의 `GameClient.exe`를 실행합니다. 실행 파일은 `app`, `runtime` 폴더와 함께 두세요.
2. 각자 다른 게임 계정으로 회원가입한 뒤 로그인하고 닉네임을 정합니다.
3. 한 명이 **방 만들기**로 방을 열고, 다른 한 명이 **방 참가**에서 그 방을 찾아 입장합니다.
4. 두 사람 모두 **준비**를 누르면 시작합니다. 한 PC에서 두 창을 열고 서로 다른 계정으로 접속할 수도 있습니다.

이동은 **WASD**, 공격은 **방향키**, 아이템 획득과 계단 이용은 **E**입니다. [조작법과 접속 도움말](FinalGame/PLAY.txt)을 참고하세요.

## 핵심 기능

- 첫 로그인에서 닉네임을 설정한다. 한글·영문·숫자·밑줄 1~12자이며 중복 가능하다. 설정 → 닉네임 변경에서 바꿔도 계정 고유 태그(예시 `#A12BC345`)와 기록은 유지된다. 기존 계정도 첫 로그인에서 태그를 발급받는다.
- 가입·로그인, 이름과 ID로 방 찾기, 방 생성과 자동 입장, 두 명 대기실·준비 취소·퇴장·재접속.
- 방 목록은 생성·인원·경기 상태가 바뀔 때 서버에서 갱신하며, 마지막 참가자가 나간 생성 방은 정리한다.
- v8은 두 스테이지의 방 연결과 내부 배치를 생성한다. 두 플레이어가 같은 지도에서 일반방·상점방·황금방·보스방을 탐험한다.
- 로비 → [도감](docs/CODEX.md)에서 일반 몬스터 3종, 보스 2종, 아이템 20종과 해금 보상을 확인한다. 기본 v8에서도 몬스터가 떨어뜨린 아이템 옆에서 E를 눌러 획득한다.
- 아이템 모드 `-ProtocolVersion 9`는 황금방 개인 선택과 상점 구매를 추가한다. `run-mvp-preview.ps1 -Items`로 바로 연습할 수 있다. [아이템 효과와 실행](docs/ITEMS.md)
- 보스는 1스테이지 VS Code, 2스테이지 클로드다. 클로드는 체력 절반에서 변신하고 쪽지·광선·내려찍기를 사용한다. [클로드 보스 연습](docs/CLAUDE_BOSS.md)
- 계정과 업적은 서버의 SQLite에 저장한다. 경기 골드는 상점방에서 사용하며 경기 종료 시 사라진다. 혼자 탐험하려면 `FinalGame/run-mvp-preview.ps1`를 실행한다.
- 기존 v5의 WASD 이동·방향키 발사·아이템·3웨이브 게임은 `-ProtocolVersion 5`로 별도 실행한다.
- 연속 이벤트 순번과 SHA-256 연결 기록으로 클라이언트의 경기 기록 일관성을 확인한다.
- TLS 1.3과 서버 인증서 SHA-256 fingerprint를 검증하고 HELLO/WELCOME으로 프로토콜 버전을 확인한다. 서버 identity는 재시작 후에도 유지된다.
- 같은 PC의 여러 클라이언트도 각각 별도의 플레이어로 접속한다.
- 경기 중 연결이 끊기면 서버가 45초 동안 자리를 유지하고 클라이언트가 자동으로 다시 연결한다. 유예 중인 캐릭터는 피해를 받지 않으며, 다시 로그인해도 같은 경기로 돌아간다.
- 게임 중 `1` 여기로, `2` 도와줘, `3` 집중 공격 신호를 보낸다. 위치와 대상은 서버가 정하고 팀원 화면에 3초 동안 표시한다.
- 대기실의 **대화** 또는 경기 중 **Enter**로 채팅한다. 참가자끼리, 관전자끼리 대화가 분리된다. `list` 또는 `/list`로 같은 방 명단을 확인한다. `/w #A12BC345 내용`으로 역할과 관계없이 한 사람에게 귓속말을 보낸다.
- 방 목록의 `관전`으로 진행 중인 방을 최대 4명까지 관전한다. 관전자는 원장 전체를 검증한 뒤 화면을 보고 채팅할 수 있지만 조작하지 않는다.

## 소스 구조

아래 경로는 `FinalGame/` 기준입니다.

| 위치 | 역할 |
|---|---|
| [`src/main/java/client/`](FinalGame/src/main/java/client/) | 클라이언트 접속, 로비·설정 화면, 오디오 |
| [`src/main/java/server/`](FinalGame/src/main/java/server/) | 서버 실행·틱, 방 관리, 인증, SQLite 저장 |
| [`src/main/java/network/`](FinalGame/src/main/java/network/) | TLS·전송 설정, 메시지 코덱, 경기 원장 |
| [`src/main/java/game/api/`](FinalGame/src/main/java/game/api/) · [`account/`](FinalGame/src/main/java/account/) | 게임 입력·스냅샷과 계정·도감의 공유 타입 |
| [`src/main/java/game/coop/`](FinalGame/src/main/java/game/coop/) | 협동 던전의 전투, 방 배치, 아이템, 화면 |
| [`src/main/java/game/legacy/`](FinalGame/src/main/java/game/legacy/) | v5 전투·렌더링과 3웨이브 모드 |
| [`src/test/java/`](FinalGame/src/test/java/) · [`test/`](FinalGame/test/) | 기능별 테스트 소스와 테스트 실행 스크립트 |
| [`src/launcher/java/`](FinalGame/src/launcher/java/) · [`src/preview/java/`](FinalGame/src/preview/java/) | 개발용 업데이트 런처와 서버 없는 던전 연습 |
| [`assets/`](FinalGame/assets/) · [`artwork/`](FinalGame/artwork/) | 게임에 배포하는 리소스와 그림 제작 원본·도구·미리보기 |

역할별 Java 폴더를 재귀적으로 컴파일합니다. 기존 실행 명령과 배포 런처에서 쓰는 클래스 이름은 유지합니다. 그림을 다시 내보내는 절차는 [에셋 제작 안내](FinalGame/artwork/README.md)에 있습니다.

서버와 클라이언트의 전송 규칙은 [공통 계약](docs/CONTRACT.md), 스테이지와 몬스터 구성은 [던전 개발 계획](docs/DUNGEON_PLAN.md)에 정리했습니다. 공통 계약의 검사 예제와 A/B 개발 흐름은 [M0 작업 인계](docs/M0_HANDOFF.md)에서 볼 수 있습니다.

## 실행과 검사

[실행 방법과 서버 지문 설정](RUN.md)을 따른다. 개발에는 JDK 21 이상이 필요하며, Windows 배포본은 Java 런타임을 포함한다.

```powershell
.\FinalGame\test\run-lobby.ps1
.\FinalGame\test\run-auth.ps1
.\FinalGame\test\run-room.ps1
.\FinalGame\test\run-team.ps1
.\FinalGame\test\run-weekly.ps1
.\FinalGame\test\run-m0.ps1
.\FinalGame\test\run-mvp-game.ps1
.\FinalGame\test\run-security.ps1
.\FinalGame\test\run-prototype.ps1
.\FinalGame\test\run-presentation.ps1
.\FinalGame\test\run-player-animation.ps1
```

기본 접속은 같은 PC 전용이다. LAN·다른 인터넷망 접속 조건은 실행 안내에 정리했다. 생성된 빌드·배포 파일과 서버 identity 파일은 저장소에 포함하지 않는다.

Railway 배포와 TCP Proxy/Volume 설정은 [RAILWAY.md](RAILWAY.md)를 참고한다.
