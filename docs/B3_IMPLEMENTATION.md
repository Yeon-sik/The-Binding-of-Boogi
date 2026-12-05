# B 게임 화면과 로컬 연습

2026-11-08. `MvpGameScreen`을 공통 `GameScreen`에 맞춰 구현하고 서버 없이 실제 전투 모듈을 플레이하는 연습 창을 추가했다. A 소유의 로그인·방·통신·원장 코드와 기존 v5 동결 파일은 수정하지 않았다.

## 실행

저장소 루트에서 실행한다. JDK 21 이상이 필요하며 Railway 서버는 필요하지 않다.

```powershell
.\FinalGame\run-mvp-preview.ps1
```

- WASD로 이동하고 방향키를 눌러 직선 공격한다. 방향키를 계속 누르면 연사한다.
- 상단의 조작 플레이어 선택으로 P1 또는 P2를 조작한다. 선택하지 않은 캐릭터는 대기하며 자동으로 공격하지 않는다.
- `다시 시작`은 두 플레이어의 체력과 스테이지를 초기화한다. `일시정지`·`계속하기`로 전투 시간을 멈추거나 재개한다.
- 이 창은 로컬 연습용이며 로그인·계정 저장·실제 서버 접속 기능을 제공하지 않는다.

현재 기본 실행은 [고정 방 모드](FIXED_ROOMS_IMPLEMENTATION.md)다. 스테이지마다 일반방 3개와 임시 보스방 1개를 탐험하고, 문 중앙으로 이동해 방을 바꾼다. 아래 7개 화면 검사에는 이전 최소 모드의 회귀 검사도 포함한다.

캐릭터·종이 탄환·몬스터의 최신 이미지와 이동 중 공격 합성은 [에셋 연결 기록](ASSET_INTEGRATION.md)을 따른다.

## 파일과 연결

| 파일 | 책임 |
|---|---|
| `src/main/java/game/coop/view/MvpGameScreen.java` | 공통 `GameScreen` 구현, WASD·방향키 바인딩, 상태·체력·결과 표시 |
| `src/main/java/game/coop/view/MvpGamePresentation.java` | 표시 좌표 보간. 전투 판정이나 입력에 사용하지 않음 |
| `src/main/java/game/coop/view/MvpArenaRenderer.java` | 상상부기·몬스터·총알·전환·결과 그리기, 표시용 방향·모션 |
| `src/main/java/game/coop/view/MvpSprites.java` | 저장소의 이미지와 Galmuri 폰트 로딩. 에셋이 없으면 기본 도형·폰트로 표시 |
| `src/preview/java/MvpLocalPreview.java` | 테스트 드라이버와 화면의 연결, 플레이어 선택·재시작·로컬 50ms 틱 |
| `src/test/java/coop/screen/MvpGameScreenTest.java` | 가짜 sink·샘플 상태·실제 모듈로 입력 및 화면 검사 |

A는 EDT에서 다음 순서로 호출한다.

1. `new MvpGameScreen()`의 `component()`를 자신의 창에 붙인다.
2. `enterRoom(selfPlayerId, sink)`로 인증된 자기 플레이어와 실제 입력 송신기를 전달한다.
3. `showLobby(...)`, `showGame(verifiedSnapshot)`으로 검증된 타입 객체만 전달한다.
4. 퇴장·연결 종료 때 `leaveRoom()`을 호출한다. 화면은 키 상태·보간·표시·타이머를 정리한다.

게임 키는 B 컴포넌트와 그 하위에만 바인딩한다. A의 텍스트 입력에 포커스가 있으면 처리하지 않으며, 포커스를 잃으면 정지 입력을 보낸다. 짧은 눌림·해제는 즉시 전달한다. 키를 유지할 때 이동 요청은 50ms, 공격 요청은 150ms 간격으로 갱신한다. 전환·사망·경기 변경·종료에는 누르던 키를 비운다. 서버의 발사 간격과 충돌 판정은 `MvpGameModule`이 담당한다.

`MvpLocalPreview.Session`은 공통 경계에 맞추기 위해 테스트용 `VerifiedSnapshot` 봉투를 만든다. 여기의 고정 해시는 실제 원장 검증 결과가 아니며, 이 클래스는 테스트 폴더에만 둔다. 운영 연결에서는 A가 검증한 봉투로 교체한다.

로컬 연습 스크립트는 `mvp.assets` JVM 속성으로 `FinalGame/assets`의 절대 경로를 전달한다. A의 실제 실행·패키징에 연결할 때도 에셋 경로 또는 동등한 배포 방식을 지정해야 한다.

## 검사

```powershell
.\FinalGame\test\run-mvp-game.ps1
.\FinalGame\test\run-m0.ps1
.\FinalGame\test\run-security.ps1
```

B 검사 실행기는 전투 11개 그룹에 더해 다음 화면 7개 그룹을 실행한다.

1. 자기 플레이어·대기방·체력·스테이지 표시와 동일 컴포넌트 반환.
2. 실제 Swing 키 바인딩의 이동·대각선·키 해제·방향키 우선순위·50ms 갱신.
3. 포커스 상실 시 정지, 텍스트 입력 보호, sink 실패 처리.
4. 전환·사망·결과·퇴장 시 입력 초기화와 늦은 상태 무시.
5. 좌표 보간, 오래된 상태 무시, 같은 틱의 새 취소 이벤트, 경기 변경 초기화.
6. 화면 입력 → 로컬 드라이버 → 실제 몬스터 처치 → 2스테이지 표시, 조작자 전환 및 재시작.
7. 실제 컴포넌트를 플레이·전환·클리어·대기 상태의 PNG로 렌더링.

화면 검사는 headless Swing으로 실행하며 서버·DB를 사용하지 않는다. 출력 이미지는 Git에서 제외되는 `build/mvp-screen/`에 생성한다. 전체 B 클래스는 기존 `jdeps` 검사로 소켓 API 의존을 확인한다.

## 다음 확장

로컬 연습에는 [고정 일반방·보스방·문·미니맵](FIXED_ROOMS_IMPLEMENTATION.md)을 추가했다. 상점방·황금방과 실제 전송 연결은 [여러 방 스테이지 개발 계획](DUNGEON_PLAN.md)을 따른다. A는 탐험 방과 방문 회차를 검증한 최신 상태를 전달하도록 공통 계약을 B와 함께 확장한다.
