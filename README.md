# 네트워크 협동 게임

Java 21·Swing 기반의 네트워크 협동 게임이다. 기본 v8 클라이언트에서 회원가입·로그인 → 방 찾기·만들기 → 입장·대기실 → 두 명 준비 → 2스테이지 협동 게임을 실행한다. 서버를 실행한 PC가 게임을 운영하며 외부 인증 서비스는 사용하지 않는다.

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

| 위치·구성 | 역할 |
|---|---|
| `FinalGame/src/GameServer`, `ServerReceiver`, `GameLoop` | 연결·요청 검증·서버 갱신 |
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

현행 v5 화면은 `ArenaRenderer`와 `GameClientPanel`에 있다. M1부터 새 게임 화면은 `GameScreen` 구현으로 만들고, 병렬 작업 동안 v5 게임·화면 파일은 동결한다([파일 소유와 동결 규칙](docs/M0_IMPLEMENTATION.md)). 모든 Java 소스는 `FinalGame/src/`에 있다.

서버와 클라이언트의 전송 규칙은 [공통 계약](docs/CONTRACT.md), 스테이지와 몬스터 구성은 [던전 개발 계획](docs/DUNGEON_PLAN.md)에 정리했다.

A/B는 [M0 확정·작업 시작·기능별 모듈 검사 안내](docs/M0_HANDOFF.md)에서 공통 기준 커밋, 담당별 첫 작업, 현재 실행 가능한 검사와 추가할 검사를 확인한다.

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
