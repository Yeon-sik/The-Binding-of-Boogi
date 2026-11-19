# 병렬 개발 공통 계약

이 문서는 현재 v7·v8의 Java 모듈과 전송 형식을 설명한다. 기본 서버와 GUI는 v8이며 동일한 프로토콜 버전끼리 연결한다. 실행 명령은 [실행 안내](../RUN.md), 초기 인계 기준은 [M0 구현 기록](M0_IMPLEMENTATION.md)에 있다.

## 1. 경기 범위와 규칙

| 항목 | 현재 규칙 |
|---|---|
| v8 | `mvp-random-rooms-gold-1`. 스테이지마다 방 연결과 내부 구조를 생성한다. 1스테이지 6~7개 방, 2스테이지 8~9개 방을 구성한다. |
| v7 | `mvp-gold-1`. 두 스테이지의 선형 전투를 지원한다. |
| 참가 | 방 정원 두 명, 서버당 최대 16개 방. 같은 PC에서도 서로 다른 계정으로 참가할 수 있다. |
| 시작 | 두 참가자가 모두 준비하면 한 경기만 시작한다. 준비를 취소할 수 있다. |
| 진행 | v7은 스테이지의 적을 처치하면 완료한다. v8은 방의 적을 처치하면 문이 열리고, 보스방을 클리어하면 스테이지를 완료한다. |
| 전환과 종료 | 첫 스테이지 완료 후 40틱 뒤에 다음 스테이지를 시작한다. 마지막 스테이지를 완료하면 클리어한다. 전원 사망은 실패, 참가자 이탈이나 연결 종료는 경기 취소로 처리한다. |
| 입장과 퇴장 | 생성자는 자동 입장한다. 방 참가 요청은 대기 중에 받는다. 퇴장 시 연결과 로그인은 유지된다. 기본 `R1`·`R2`는 유지하고, 생성 방은 비면 정리한다. |
| 다시 시작 | 종료 후 준비 상태를 해제한다. 두 참가자가 다시 준비하면 새 경기 ID를 발급한다. |
| 이동과 보상 | WASD로 이동하고 방향키로 공격한다. v8 던전에서는 가속과 감속을 적용한다. 골드는 살아 있는 참가자가 접촉하면 서버에서 획득을 확정한다. |
| 저장과 복구 | SQLite에 경기 기록과 획득을 저장한다. 다시 시작할 때 미정산 경기를 복구하고 중단 처리한다. |

v8의 방 종류와 이동 규칙은 [던전 구현과 개발 계획](DUNGEON_PLAN.md), 보상과 계정 복구는 [계정 자산 정산](ACCOUNT_SETTLEMENT.md)에 정리한다. v5의 독립 실행과 조작은 [실행 안내](../RUN.md#v5-조작과-호환성)를 따른다.

## 2. 책임과 변경 소유권

| 영역 | A | B |
|---|---|---|
| 연결·보안 | TLS, 프레임 제한, 버전 확인, 송수신 큐, 연결 종료 | 검증된 입력·상태 인터페이스 사용 |
| 계정·방 | 인증, 계정과 연결의 대응, 방 소속·준비·입장·퇴장 | 전달받은 참가자 정보 사용 |
| 서버 실행 | 방별 입력·틱·이탈 처리의 순서 보장 | 게임 상태 계산과 게임 규칙 판정 |
| 게임 | 게임 모듈 호출과 결과 전달 | 이동·공격·피격·처치·스테이지·승패 |
| 원장 | 순번·해시 연결·체크포인트·복제·저장 | 이벤트의 의미와 게임 진행 결과를 재현하는 규칙 |
| 클라이언트 | 로그인·방 선택 흐름, 검증된 상태 전달 | 게임 입력·캐릭터·스테이지 화면·디자인 |
| 공통 타입 | A/B 공동 검토 후 변경 | A/B 공동 검토 후 변경 |

B도 서버에서 실행되는 게임 코드를 작성한다. 클라이언트가 처치·스테이지 완료·보상 결과를 확정하지 않는다. B의 게임 모듈은 소켓, 비밀번호, SQL, 해시 계산, Swing 객체에 의존하지 않는다. B의 렌더러는 읽기 전용 상태를 받는다.

클라이언트에서 A는 검증한 `VerifiedSnapshot`과 `LobbySnapshot`을 Swing 이벤트 디스패치 스레드(EDT)에서 `GameScreen`에 전달한다. B는 `enterRoom(selfPlayerId, sink)`로 받은 `GameInputSink.send(GameInput)`으로 입력을 넘긴다. A가 요청에 `requestId`, `roomId`, `matchId`, `stageId`와 v8의 방 방문 정보를 붙인다. 확정 이벤트는 클라이언트 원장과 지도 검증에 사용하며, 화면에는 검증된 상태를 전달한다.

B의 게임 모듈에서 예외가 나면 A의 방 실행부가 해당 경기만 취소한다. B의 코드 오류가 서버 전체, 다른 방, 연결을 종료시키지 않는다(7절).

## 3. 식별자와 인증

| 식별자 | 발급·수명 |
|---|---|
| `accountId` | A가 가입 시 발급. SQLite에 저장되어 서버 재시작 후에도 유지 |
| `sessionId` | A가 연결에 발급. 재접속 시 새 값. 계정과 별개 |
| `roomId` | 방의 수명 동안 유지. 기본 방은 `R1`·`R2` |
| `matchId` | 경기 시작마다 새 값. 두 스테이지에서 동일한 값 유지 |
| `playerId` | 방 참가 시 서버가 발급. 방 소속과 경기 참가 명단에 연결 |
| `stageId` | 경기 안의 스테이지 번호. 진행 전 0, 실제 스테이지 1·2 |
| `entityId` | 경기 안에서 유일. 스테이지가 바뀌어도 몬스터·총알 ID 재사용 금지 |

사용자 신원은 A가 연결에서 확인한다. 요청에 담긴 임의의 계정·플레이어 ID를 신원 근거로 사용하지 않는다. IP나 컴퓨터 정보로 계정을 합치거나 실행창 수를 제한하지 않는다. `playerId`는 연결이 아니라 방 소속에 연결한다. MVP에서는 재접속하면 새 참가자가 되지만, 이후 재접속 유예를 추가할 때 같은 `playerId`에 새 세션을 다시 연결할 수 있도록 이 구분을 유지한다.

계정·세션·경기 ID의 텍스트는 하이픈 없는 소문자 UUID 32자리로 통일한다. 방·플레이어·몬스터·총알 ID는 각각 `R<n>`, `P<n>`, `M<n>`, `B<n>`이며 n은 양의 정수다. `playerId`의 유일성 범위는 방, 몬스터·총알 ID의 범위는 경기다. `rulesVersion`은 선택한 게임 규칙의 ID이며 원장 `schemaVersion`은 1이다. 규칙 버전과 스테이지 정의는 경기 시작 시 고정하고 진행 중 바꾸지 않는다.

v7·v8은 `AuthService`와 `UserStore` 경계로 가입·로그인을 처리한다. 서버는 계정 ID, 아이디, salt, 비밀번호 해시를 SQLite에 저장한다. 같은 계정의 동시 로그인은 거부하며 서로 다른 계정은 같은 PC에서도 허용한다. 연결 종료 시 세션을 해제한다.

## 4. Java 모듈 경계

다음은 현재 모듈 경계다. Java 게임 계약은 `FinalGame/src/networkgame/game/api`에 둔다. 제네릭 `S` 하나로 B가 소유한 상태 타입을 표현하므로 A는 상태 내부를 조회하거나 형변환하지 않는다. 별도 프레임워크나 멀티모듈 빌드는 필요하지 않다.

```java
interface GameModule<S> {
    StepResult<S> start(MatchSetup setup);
    StepResult<S> handle(S state, ActorContext actor, GameInput input);
    StepResult<S> advance(S state, long nextTick);
    StepResult<S> abort(S state, AbortReason reason);
    GameSnapshot snapshot(S state);
}

record StepResult<S>(S nextState, List<GameDomainEvent> events,
                     GameModule.GameError error, List<RewardGrant> rewards) { }
```

- `MatchSetup`: `roomId`, `matchId`, `rulesVersion`, `playerIds`, `stageDefinitionIds`, `startTick`. 목록은 복사해 고정한다. B는 스테이지 정의 ID를 경기 시작 시 고정한 `RuleSet`에서 해석한다. 참가 정원 두 명은 A의 방 정책이며 공통 타입에 고정하지 않는다.
- `MatchPlan`: B가 게임 모듈과 함께 제공하는 `rulesVersion`과 `stageDefinitionIds` 순서. A는 서버 구성 지점에서 모듈과 함께 받아 `plan.setup(roomId, matchId, playerIds, startTick)`으로 `MatchSetup`을 만든다. 스테이지 수·정의 변경은 B의 `MatchPlan` 값만 바꾸며 A의 방 실행부를 바꾸지 않는다(T18).
- 모듈 인스턴스: 구현은 경기 상태를 인스턴스 필드에 두지 않고 불변 설정만 가진다. 무작위 값이 필요하면 시드를 `S`에 둔다. A는 여러 방에서 한 인스턴스를 공유할 수 있으므로 서로 다른 `S`에 대한 동시 호출이 안전해야 한다. 같은 `S`에 대한 호출은 방 실행 순서 안에서만 한다.
- `GameModule.ActorContext`: 서버가 확인한 `playerId`. 연결과 계정의 대응 정보는 A가 보유한다.
- `S`: B가 소유하는 게임 상태 타입. A는 상태를 보관하고 다음 호출에 전달하며 내부 필드를 직접 변경하지 않는다. 별도 `GameState` 상속 계층은 만들지 않는다.
- `GameInput.Move`, `GameInput.Attack`: 값 범위를 검사하는 이동·공격 record. 준비·입장·퇴장은 A가 처리하고 시작·취소 호출로 연결한다.
- `GameDomainEvent`: B가 정하는 `stageId`, 이벤트 종류와 타입별 데이터. 방·경기·틱은 A가 현재 실행 문맥에서 확인하고, 순번·해시는 A만 부여한다.
- `StepResult<S>`는 처리 후 상태와 복사한 이벤트·보상 목록을 담는다. `error == null`이면 수락이다. 규칙상 거절은 기존 상태와 사유를 반환하며 이벤트·보상 목록을 비워 둔다. 거절은 상태 변경 전에 판정한다.
- `GameSnapshot`: 플레이어·몬스터·총알·골드·스테이지·던전 진행 상태의 읽기 전용 사본.
- `GameModule.AbortReason`: `PLAYER_LEFT`, `CONNECTION_LOST`, `INTERNAL_ERROR`. `abort`는 이미 종료된 경기에서 새 종료 이벤트를 만들지 않는다.

`StubGameModule`, `GameModuleDriver`, `GameModuleChecker`는 `FinalGame/test/networkgame/game/api`에서 사용한다. 스텁은 유효한 공격 한 번으로 몬스터를 처치해 방 흐름을 검사한다. 드라이버는 모듈을 직접 호출하고 검사기는 계약 위반을 확인한다.

| 공통 데이터 | 필드 |
|---|---|
| `GameSnapshot` | `tick`, `phase`, `stageId`, 플레이어·몬스터·총알·골드 목록과 선택적 `dungeon` |
| 플레이어 | `playerId`, `x`, `y`, `hp`, `maxHp`. 생존 여부는 `hp > 0`으로 판정 |
| 몬스터 | `entityId`, `kindId`, `x`, `y`, `hp`, `maxHp`와 선택적 `attack(facing, frame)` |
| 총알 | `entityId`, `ownerId`, `x`, `y`와 선택적 `facing`. 소유자는 참가자 또는 몬스터다. |
| 골드 | `entityId`, 중심 `x`·`y`, `gold` |
| 던전 | 현재 `RoomVisit`, 방문·클리어 집합, 준비된 `DungeonLayout` |
| `VerifiedSnapshot` | A가 붙이는 `schemaVersion`, `roomId`, `matchId`, `rulesVersion`, `sequence`, `headHash`와 `game: GameSnapshot` |
| `LobbySnapshot` | A가 제공하는 `roomId`, `phase`(`WAITING`/`PLAYING`), `members`의 `playerId`·`ready` |

스냅샷 좌표는 정수 px로 표현한다. 플레이어 좌표는 캐릭터 사각형의 좌상단, 몬스터·총알 좌표는 중심이다. B의 내부 물리 계산은 소수 좌표를 사용해도 된다. MVP의 캐릭터 크기는 기존 28px다. 체력은 `0..maxHp`로 해석한다. 규칙 버전·종류·스테이지 정의 ID와 `PLAYER_DOWN`·`MATCH_FAILED`의 사유는 영문·숫자·밑줄·하이픈 1~32자 식별자로 제한하며, 사유 식별자는 B가 정한다. 공통 record는 생성 시 3절의 ID 형식, 이 식별자 형식, `MATCH_STARTED` 외 `stageId >= 1`, 스냅샷 안의 플레이어·개체 ID 중복을 검사한다. `VerifiedSnapshot`은 `schemaVersion`·`sequence`가 1 이상이고 `headHash`가 SHA-256 소문자 16진수 64자여야 하며, `LobbySnapshot`의 구성원 ID는 중복될 수 없다.

A는 B의 GameSnapshot을 원장 체크포인트와 함께 VerifiedSnapshot으로 감싼다. 클라이언트 검증을 통과한 뒤 B의 화면에 전달한다. `RoomMatchReplica`가 연결된 원장과 대조해 검증한다. B의 게임 모듈은 원장의 순번·해시를 생성하거나 조회하지 않는다. A가 관리하는 대기방 준비 상태도 경기 데이터와 분리한다.

플레이어 위치의 기준은 스냅샷 하나이며, v5의 `STATE`처럼 위치를 따로 보내는 메시지는 v7·v8에서 쓰지 않는다. 첫 경기 전 대기방에는 GameSnapshot이 없고 대기방 상태만 표시한다. 경기 종료 후에는 마지막 GameSnapshot과 대기방 상태를 함께 표시하고, 새 경기가 시작되면 교체한다. 대기방 상태와 게임 갱신은 같은 방 실행 순서에서 송신해 순서가 뒤바뀌지 않게 한다.

클라이언트에 공개되는 것은 `snapshot`이 만든 사본뿐이다. A는 한 처리 결과의 이벤트를 원장에 모두 붙인 뒤 스냅샷을 공개한다. v7·v8 서버는 필요한 SQLite 저장을 마친 후 해당 틱을 공개한다.

## 5. 입력과 응답 계약

접속은 TLS 1.3과 인증서 지문 확인 뒤 `HELLO|8` / `WELCOME|8|<sessionId>`로 시작한다. v7은 양쪽 버전 값을 7로 사용한다. 계정 이름과 비밀번호, 방 이름의 `b64`는 UTF-8을 padding 없는 URL-safe Base64로 인코딩한 값이다. `requestId`는 세션 안에서 증가하며 서버가 계정과 행위자를 세션에서 확인한다. 아이디는 영문·숫자·밑줄 3~24자, 비밀번호는 8~128자다.

```text
SIGNUP|requestId|b64(username)|b64(password)
LOGIN|requestId|b64(username)|b64(password)
LIST_ROOMS|requestId
CREATE_ROOM|requestId|b64(name)
JOIN_ROOM|requestId|roomId
LEAVE_ROOM|requestId|roomId
SYNC_REQUEST|requestId|roomId
SET_READY|requestId|roomId|ready
MOVE_INPUT|requestId|roomId|matchId|stageId|dx|dy
ATTACK|requestId|roomId|matchId|stageId|dx|dy
RESULT|requestId|status|value
ROOMS|roomId,members,phase,b64(name);...
LOBBY|roomId|phase|playerId,ready;...
```

`ready`는 `0` 또는 `1`이다. v8의 이동과 공격에는 `|dungeonRoomId|roomVisit`을 추가한다. 현재 방 ID와 방문 번호가 맞지 않는 입력은 `STALE_ROOM`으로 버린다. v7의 입력은 방문 필드 없이 전송한다. 이동의 `dx`와 `dy`는 각각 -1, 0, 1이며, 공격은 상하좌우 한 방향을 요구한다.

목록 조회 결과의 `value`는 `ROOMS`의 목록 부분과 같다. 생성 성공은 `roomId,playerId`, 입장 성공은 `playerId`, 로그인 성공은 `accountId`를 반환한다. 방 이름은 앞뒤 공백과 제어 문자를 금지하고 1~32자, UTF-8 96바이트 이하를 허용한다. 방 목록이 바뀌면 로그인했고 방에 속하지 않은 세션에 `ROOMS`를 보낸다. 생성과 입장에서는 `RESULT`보다 `LOBBY`가 먼저 도착할 수 있다.

`SYNC_REQUEST`는 방 입장 후 원장과 최신 상태를 동기화한다. 준비는 대기 중인 방에서 바꾸고, 진행 중 퇴장하면 경기를 취소한다. 유효하게 큐에 들어간 게임 입력은 성공 응답 없이 진행 결과로 확인한다. 형식·멤버십 오류에는 `BAD_FORMAT` 또는 `NOT_MEMBER` 등의 응답이 올 수 있다. 틱에서 불일치한 경기·스테이지·방 방문과 진행 상태에 맞지 않는 입력은 서버가 거절 사유를 기록하고 버린다.

## 6. 확정 이벤트와 상태 전이

| 이벤트 | 데이터 | 생성 주체·의미 |
|---|---|---|
| `MATCH_STARTED` | 참가자 ID 목록, 총 스테이지 수 | B의 `start`. 참가 명단과 스테이지 수 고정 |
| `STAGE_STARTED` | 스테이지 정의 ID, v8의 방 배치 | B. 해당 스테이지 시작 |
| `DUNGEON_ROOM_DISCOVERED` | 방 ID·방문 회차 | B. v8에서 방 첫 방문 |
| `DUNGEON_ROOM_CLEARED` | 방 ID·방문 회차 | B. v8에서 방 첫 클리어 |
| `MONSTER_SPAWNED` | 몬스터 ID·종류·생성 좌표·최대 체력 | B. 존재하는 처치 대상 등록 |
| `MONSTER_KILLED` | 몬스터 ID·처치자 ID | B. 서버에서 치명타가 확정된 경우 한 번 |
| `PLAYER_DOWN` | 플레이어 ID·사유 | B. 생존 상태 종료 |
| `STAGE_CLEARED` | 추가 데이터 없음 | B. 현재 스테이지 생존 몬스터가 없을 때 한 번 |
| `MATCH_CLEARED` | 추가 데이터 없음 | B. 마지막 스테이지 완료 후 한 번 |
| `MATCH_FAILED` | 실패 사유 | B. 전원 사망 |
| `MATCH_ABORTED` | 취소 사유 | A의 퇴장·연결 종료 통지를 B의 `abort`로 처리. 게임 모듈 예외로 경기를 끝낼 때는 A가 내부 오류 사유로 직접 확정 |

경기 상태는 `RUNNING → TRANSITION → RUNNING → CLEARED`다. `start`의 결과가 곧 `RUNNING`이므로 별도의 시작 대기 상태를 두지 않는다. `start` 호출이 예외로 끝나면 경기는 시작되지 않은 것이며, A는 그 `matchId`의 원장을 만들지 않고 준비 상태를 해제한다. 따라서 `MATCH_ABORTED`는 항상 `MATCH_STARTED` 뒤, `stageId >= 1`에서만 생긴다. 진행 중 전원 사망은 `FAILED`, 참가자 이탈·서버 내부 오류는 `ABORTED`로 끝난다. 종료 상태는 다시 진행 상태로 돌아가지 않는다. 재시작은 새 `matchId`의 경기다.

경기는 `MATCH_STARTED`와 첫 `STAGE_STARTED`로 시작한다. v8에서는 시작방의 방문과 클리어도 같은 틱에 기록한다. 보스방 클리어 또는 v7의 적 처치로 스테이지가 끝나면 `STAGE_CLEARED`를 기록한다. 첫 스테이지는 전환 시간을 거쳐 두 번째 스테이지로 진행하고, 마지막 스테이지는 `MATCH_CLEARED`로 마친다.

틱 사이에 도착한 입력은 다음 틱 처리 직전에 도착 순서대로 `handle`에 전달하고, 이어서 `advance(state, nextTick)`를 한 번 호출한다. `nextTick`은 마지막 완료 틱 + 1이다. 입력 중 종료가 결정됐어도 해당 틱의 `advance`까지 수행한 뒤 전체 이벤트와 스냅샷을 공개하며, 종료된 경기의 다음 틱은 실행하지 않는다. 입력 처리 중의 스냅샷은 공개하지 않는다. `MATCH_STARTED`의 `stageId`는 0이고 첫 `STAGE_STARTED`부터 1이다. 따라서 모든 확정 이벤트는 특정 틱에 속한다. 실제 전투의 틱 안 처리 순서는 이동 → 골드 획득 → 투사체 발사·충돌 → 몬스터 이동·피격 → 전원 사망 검사 → 방·스테이지 진행 검사다. 같은 처리 결과에서 전원 사망이 확인되면 실패가 우선한다. 종료 확정 이후의 게임 입력은 거절한다.

## 7. 원장·스냅샷·저장

원장과 스냅샷은 다음 형식으로 전송한다. `pickups`는 v7·v8에서 항상 전송하며, 목록이 비어 있으면 빈 필드를 사용한다. `dungeon`은 v8의 15번째 필드다.

```text
EVENT|schemaVersion|roomId|matchId|rulesVersion|sequence|tick|stageId|type|payload|previousHash|hash
SNAPSHOT|schemaVersion|roomId|matchId|rulesVersion|sequence|headHash|tick|phase|stageId|players|monsters|bullets|pickups
SNAPSHOT|schemaVersion|roomId|matchId|rulesVersion|sequence|headHash|tick|phase|stageId|players|monsters|bullets|pickups|dungeon
```

- 개체 행은 세미콜론으로 구분한다. 플레이어 행은 `playerId,x,y,hp,maxHp`다. 몬스터 행은 `entityId,kindId,x,y,hp,maxHp`이며 공격 중에는 `facing,frame`을 덧붙인다. 총알 행은 `entityId,ownerId,x,y`이며 적 탄환에는 `facing`을 덧붙인다. 골드 행은 `G<n>,x,y,gold`다.
- `dungeon`은 `dungeonRoomId,roomVisit,visitedRoomIds,clearedRoomIds`다. ID 목록은 정렬한 뒤 세미콜론으로 구분한다. 원장의 `STAGE_STARTED`에 담긴 방 배치를 클라이언트가 확인하고 표시용 스냅샷에 결합한다.
- v8의 `STAGE_STARTED` 페이로드는 정의 ID 뒤에 방 수와 방별 ID·종류·격자 x/y·부모 인덱스·내부 구조 ID를 기록한다. 방 첫 방문과 클리어 페이로드는 방 ID와 방문 회차를 담는다.
- 이벤트 순번은 경기마다 1부터 증가한다. 스키마는 1이며, 세션의 통신 버전과 별개다. 같은 순번·내용은 다시 적용하지 않는다. 순번 누락, 다른 해시 또는 경기 식별자 불일치는 검증 실패로 처리한다. 오래된 스냅샷은 화면에 반영하지 않는다.
- SHA-256 입력은 스키마(int32), 방·경기·규칙 ID, 순번·틱(int64), 스테이지(int32), 타입 문자열, 페이로드 길이(int32)와 바이트, 이전 해시 문자열 순이다. 문자열은 UTF-8 바이트 길이(int32) 다음에 값이 오며 정수는 big-endian이다. 페이로드는 전송할 때 URL-safe Base64로 인코딩한다. 최초 이전 해시는 `NetworkGame.Genesis.v1` 문자열과 스키마·방·경기·규칙 ID를 같은 규칙으로 인코딩해 구한다. 실제 직렬화는 [MatchLedger](../FinalGame/src/networkgame/protocol/MatchLedger.java)를 따른다.

방 입력·틱·상태 발행은 게임 실행 순서에서 처리한다. 네트워크 수신 쪽에서 인증 및 요청 검증을 하고, 방 요청은 대기열에 등록한다. 스냅샷·이벤트·획득은 SQLite에 커밋한 뒤 전송한다. 모듈 예외는 해당 경기를 취소하고, DB I/O 실패는 서버 종료 경로로 전달한다. 클라이언트는 방 상태와 원장을 검증한 최신 스냅샷만 EDT에서 화면에 넘긴다. [정산과 복구](ACCOUNT_SETTLEMENT.md)

### 저장 데이터 호환

SQLite 복구는 이전 v6의 13필드 스냅샷과 v7·v8의 14·15필드 스냅샷을 읽는다. v6 데이터에는 `pickups`와 `dungeon`이 없다. 현재 네트워크 접속에는 서버와 일치하는 v7·v8 버전을 사용한다. 프레임 크기는 줄바꿈을 제외한 UTF-8 4096바이트가 상한이다.

## 8. 후속 개발과 계약 변경

게임 설정·몬스터 배치·추적 규칙·표현만 바뀌고 기존 타입으로 표현되면 B가 변경한다. 메시지·이벤트 종류·필드·정규화 인코딩·자원 상한이 바뀌면 A/B가 이 문서와 fixture를 함께 갱신한다. 게임 결과 의미나 설정이 달라지면 `rulesVersion`을 올린다. 배포된 클라이언트와 호환되지 않는 전송 변경에는 통신 버전도 올린다.

걷기 자세처럼 표시 전용인 상태는 클라이언트에서 계산한다. 서버가 확정하는 몬스터 공격 방향과 프레임, 적 탄환 방향은 7절의 스냅샷에 포함한다.

현재 계정별 결과는 `(matchId, accountId)`를 기준으로 한 번만 정산한다. 스냅샷·획득·종료 정산의 저장 규칙과 검사 명령은 [계정 자산 정산](ACCOUNT_SETTLEMENT.md)에 있다. 계정 UI와 상점 구매는 후속 범위다.

다음은 후속 검토 항목이며 MVP 완료 조건은 아니다.

- 재접속 유예: 연결이 끊긴 참가자의 자리를 정해진 시간 동안 유지한다. `playerId`와 세션을 분리한 현재 구조 위에서 A가 추가하며 B의 계약은 바꾸지 않는다.
- 지연 대응: 통합 단계부터 Railway 환경의 왕복 지연을 측정한다. 로컬 예측 이동이 필요하다고 판단되면 스냅샷에 플레이어별 마지막 반영 입력 번호(`requestId`)를 추가한다(공통 계약 변경).
- 연결을 유지한 재동기화: 후보 복제본에서 처음부터 검증하고 성공한 원장·진행 요약·스냅샷을 함께 교체한다.

## 9. 변경 기록

- v7은 SQLite 정산과 접촉 골드를 추가했다.
- v8은 랜덤 던전 배치, 방 방문 회차, 관련 이벤트와 스냅샷 필드를 추가했다.

v0.5 (A의 v6 실제 클라이언트 연결)

- 메모리 가입·로그인·세션과 방 찾기·생성·입장·대기실의 실제 Swing 경로 연결
- `CREATE_ROOM`, 이름을 포함한 목록 응답, `ROOMS` 변경 알림, 16개 방·이름 상한
- 생성자 자동 입장, 마지막 참가자 퇴장 시 생성 방 정리, 퇴장 후 로그인 유지
- 기본 서버/GUI v6, 명시적 v5 실행 유지. B 게임 경계·원장 바이트 형식은 유지
- `run-lobby.ps1`에서 실제 Swing 컨트롤·로컬 TLS·재접속·준비·검증 상태 전달 검사

v0.4 (병렬 착수 전 보완)

- B가 제공하는 `MatchPlan`으로 규칙 버전·스테이지 목록 공급 주체를 고정(4절, T18)
- 게임 모듈 인스턴스의 무상태·공유 가능 규칙(4절)
- 공통 record의 ID·사유 식별자·stageId·중복 ID 검사, 사유를 식별자 형식으로 제한(4절)
- 클라이언트 경계 `GameScreen`·`GameInputSink`와 자기 `playerId` 전달 경로(2절)
- `STALE_MATCH`·`STALE_STAGE`는 A가 `handle` 전에 판정(5절), `start` 예외는 경기 미시작(6절)
- M1 동안 기존 v5 파일의 소유·동결·이름 규칙은 M0_IMPLEMENTATION 1절
- `LobbySnapshot`·`VerifiedSnapshot`도 생성 시 ID·순번·해시 형식 검사(4절)
- M0 드라이버가 전환 중 입력을 B의 `handle`에 전달해 5절의 `NOT_PLAYING` 거절을 검사하고, 결과마다 `GameModuleChecker`로 계약 검사(4절)
- B 전용 검사 진입점 `run-mvp-game.ps1`과 공통 소스 목록 `Get-ContractSources` 추가(M0_IMPLEMENTATION 1절)

v0.3 (M0)

- 이번 주차 최종 범위와 인계 MVP의 대체 경로를 구분
- `GameModule<S>`와 `StepResult<S>`로 상태 소유권을 고정하고 입력·이벤트·스냅샷·대기방 타입 구현
- 스테이지 정의는 고정된 규칙 버전의 ID 목록으로 전달하고 참가 정원은 방 정책으로 유지
- 스텁 게임·단계 실행 드라이버·`run-m0.ps1` 추가. 실제 전투·방·v6 전송·원장 통합은 후속 단계
- 한 틱의 입력·advance·공개 순서와 시작 이벤트의 stageId를 명시

v0.2 (v0.1 대비)

- 입력을 틱 경계에서 반영하고, 방 실행부의 단계 실행과 예외 격리를 명시(2·6·7절)
- 클라이언트 진행 검증을 `RuleSet` 값과 분리하고 `MATCH_STARTED`에 총 스테이지 수 추가(6·7절)
- 클라이언트의 A/B 경계(검증된 타입 객체만 화면에 전달)와 위치 기준 단일화(2·4절)
- 후보 상태 되돌리기 대신 규칙상 거절과 예기치 않은 예외의 경기 취소를 구분(4절)
- `requestId` 응답 보관과 `STALE_REQUEST` 제거, 게임 입력은 형식·값 오류만 응답(5절)
- MVP 동기화는 접속 시 한 번, 검증 실패는 연결 종료(7절)
- 해시 바이트 배치를 M3 초안으로 두고 fixture를 기준으로 지정(7절)
- `STARTING` 상태 제거, 기본 방 자동 참가, 방 나가기는 연결 종료, 단일 서버 프로세스 전제, 운영 모드 임시 인증 차단(1·3·5·6절)
- 상한 검사, 자유 텍스트 인코딩, 표현 전용 정보, 후속 검토 항목 추가(7·8절)
