# 네트워크 협동 게임

Java 21·Swing 기반의 네트워크 협동 게임이다. 기본 v8 클라이언트에서 회원가입·로그인 → 방 찾기·만들기 → 입장·대기실 → 두 명 준비 → 2스테이지 협동 게임을 실행한다. 서버를 실행한 PC가 게임을 운영하며 외부 인증 서비스는 사용하지 않는다.

## 핵심 기능

- 가입·로그인, 이름과 ID로 방 찾기, 방 생성과 자동 입장, 두 명 대기실·준비 취소·퇴장·재접속.
- 방 목록은 생성·인원·경기 상태가 바뀔 때 서버에서 갱신하며, 마지막 참가자가 나간 생성 방은 정리한다.
- v8은 두 스테이지의 방 연결과 내부 배치를 생성한다. 두 플레이어가 같은 지도에서 일반방·상점방·황금방·보스방을 탐험한다.
- 계정과 경기 골드는 서버의 SQLite에 저장한다. 혼자 탐험하려면 `FinalGame/run-mvp-preview.ps1`를 실행한다.
- 기존 v5의 WASD 이동·방향키 발사·아이템·3웨이브 게임은 `-ProtocolVersion 5`로 별도 실행한다.
- 연속 이벤트 순번과 SHA-256 연결 기록으로 클라이언트의 경기 기록 일관성을 확인한다.
- TLS 1.3과 서버 인증서 SHA-256 fingerprint를 검증하고 HELLO/WELCOME으로 프로토콜 버전을 확인한다. 서버 identity는 재시작 후에도 유지된다.
- 같은 PC의 여러 클라이언트도 각각 별도의 플레이어로 접속한다.

## 소스 구조

Java 소스는 `FinalGame/src/networkgame/` 아래에 있다. `client/`는 Swing과 클라이언트 연결, `server/`는 서버와 SQLite 저장, `game/`은 공통 계약과 v5·v7·v8 게임 규칙을 맡는다. 공통 메시지 형식은 `protocol/`, 연결 설정과 TLS는 `net/`에 있다. Java 테스트는 `FinalGame/test/networkgame/`에 같은 패키지 구조로 배치한다.

| 위치·구성 | 역할 |
|---|---|
| `server/GameServer`, `ServerReceiver`, `GameLoop` | 연결·요청 검증·서버 갱신 |
| `GameWorld`, `GameRules`, `WorldSnapshot` | 전투 규칙·승패·공유 상태 |
| `EventLedger`, `LedgerEntry`, `LedgerReplica`, `GameSession` | 이벤트 기록·복제 검증 |
| `GameClient`, `ClientReceiver`, `GameClientPanel` | 접속·입력·채팅·Swing 화면 |
| `RoomClientPanel`, `RoomClientSession` | 인증·방 목록·생성·대기실과 요청·수신 상태 |
| `RoomService`, `RoomRuntime`, `RoomCodec` | 인증 세션, 방 생성·정리, 방 실행 순서와 v7·v8 전송 |
| `ArenaRenderer` | v5의 캐릭터·적·총알·아이템 표현. 새 화면 디자인의 참고 코드 |
| `BoogiSprites`, `PlayerAnimation`, `PlayerSpriteRenderer` | 상상부기 공통 후드·걷기/공격 합성·독립 재생 주기 |
| `MovementInput`, `WorldPresentation` | 짧은 이동 입력 보관·화면 좌표 보간 |
| `ConnectionSettings`, `NetworkSecurity`, `IdentityStorage`, `BoundedLineReader`, `RateLimiter` | 중앙 설정·영속 TLS identity·입력 제한 |
| `FinalGame/test/` | 현재 기능의 자동 회귀 검사 |
| `FinalGame/run.ps1`, `package.ps1` | 소스 실행·Windows 배포 생성 |

v7·v8 화면은 `client/view/MvpGameScreen`에서, v5 화면은 `client/legacy/GameClientPanel`과 `ArenaRenderer`에서 시작한다. [M0 구현 기록](docs/M0_IMPLEMENTATION.md)에 초기 파일 소유권과 병렬 개발 기준을 보관한다.

서버와 클라이언트의 전송 규칙은 [공통 계약](docs/CONTRACT.md), 스테이지와 몬스터 구성은 [던전 개발 계획](docs/DUNGEON_PLAN.md)에 정리했다.

현재 문서와 이전 구현 기록의 목록은 [개발 문서 안내](docs/README.md)에 있다.

## 실행과 검사

[실행 방법과 서버 지문 설정](RUN.md)을 따른다. 개발에는 JDK 21 이상이 필요하며, Windows 배포본은 Java 런타임을 포함한다.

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

기본 접속은 같은 PC 전용이다. LAN·다른 인터넷망 접속 조건은 실행 안내에 정리했다. 생성된 빌드·배포 파일과 서버 identity 파일은 저장소에 포함하지 않는다.

Railway TCP Proxy와 Volume은 [서버 배포 안내](RAILWAY.md), 접속 설정을 포함한 Windows 배포본은 [GitHub 릴리스 안내](RUN.md#github-releases에-올리기)를 참고한다.
