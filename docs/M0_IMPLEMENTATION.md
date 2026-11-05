# M0 공통 기준점

M0는 A와 B가 상대의 실제 구현 없이 실행·검사할 수 있는 최소 계약이다. Java 21의 인터페이스·record·sealed 타입만 사용하며 현재 `FinalGame/src`의 단일 소스 폴더와 빌드 경로를 유지한다.

현재 제공하는 것은 공통 타입, 서버·클라이언트의 A/B 경계 인터페이스, 흐름 검사용 스텁, 한 틱씩 진행하는 테스트 드라이버다. 실제 전투·실패 판정, 계정·방·v6 Codec·원장·화면 연결은 M1 이후 작업이다. 현행 v5 클라이언트 실행 경로는 변경하지 않았다.

## 1. 소유권과 의존성

| 파일 (`FinalGame/` 기준) | 소유자 | 책임 |
|---|---|---|
| `src/GameModule.java` | A/B 공동 | 다섯 호출, 행위자·거절·취소 타입, 모듈 인스턴스 규칙 |
| `src/MatchPlan.java` | A/B 공동 타입, 값은 B가 제공 | 규칙 버전·스테이지 정의 ID 순서. A가 `setup(...)`으로 `MatchSetup` 생성 |
| `src/MatchSetup.java`, `GameInput.java`, `StepResult.java` | A/B 공동 | 시작 설정·게임 입력·결과 |
| `src/GameSnapshot.java`, `GameDomainEvent.java` | A/B 공동 | 화면 사본·타입별 확정 이벤트 |
| `src/ContractIds.java` | A/B 공동 | 공통 record가 생성 시 쓰는 ID·사유 형식 검사 |
| `src/VerifiedSnapshot.java`, `LobbySnapshot.java` | A/B 공동, A가 생성 | 검증 후 전달할 봉투·대기방 사본 |
| `src/GameScreen.java` | A/B 공동, B가 구현·A가 호출 | 클라이언트 A → B: 자기 playerId·대기방·검증된 스냅샷 전달 |
| `src/GameInputSink.java` | A/B 공동, A가 구현·B가 호출 | 클라이언트 B → A: 이동·공격 입력 송신 |
| `src/StubGameModule.java` | A의 검사 대역 | 게임 완료를 기다리지 않고 방 흐름 검사. `StubGameModule.PLAN` 제공 |
| `test/GameModuleDriver.java` | A/B 공동 검사 도구 | 준비·입력 순서·틱·취소를 직접 제어 |
| `test/M0AcceptanceTest.java`, `run-m0.ps1` | A/B 공동 | M0 계약 회귀 검사·실행 예제 |
| 후속 A 방 실행부 | A | 인증·정원·방·요청 검증·큐·스레드·전송·예외 격리 |
| 후속 B 게임 구현 | B | 자기 상태 타입·규칙·스테이지·`MatchPlan` 값·`GameScreen` 구현 |

### M1 동안의 기존 v5 파일

모든 클래스가 `FinalGame/src`의 기본 패키지 하나에 있고, 모든 검사·Docker·패키징이 `src/*.java` 전체를 `-Werror`로 함께 컴파일한다. 한쪽이 공유 파일의 시그니처를 바꾸면 다른 쪽 빌드가 바로 깨지므로 다음을 지킨다.

| 파일 | M1 동안 | 규칙 |
|---|---|---|
| `GameServer`, `ServerReceiver`, `GameLoop`, `GameProtocol`, `GameClient`, `ClientReceiver`, `ConsoleIO` | A | 방 실행부·v6 Codec·임시 인증으로 전환. 전환 중에도 `run-security.ps1` 통과 유지 |
| `ConnectionSettings`, `NetworkSecurity`, `IdentityStorage`, `BoundedLineReader`, `RateLimiter` | A | 재사용. 삭제하지 않음 |
| `EventLedger`, `LedgerEntry`, `LedgerReplica`, `GameSession` | A | 원장·클라이언트 검증. 게임 진행 재현 부분은 M3에서 B 모듈로 분리 |
| `GameClientPanel` | A | 접속·채팅·준비 화면을 남기고 게임 화면은 `GameScreen`으로 붙인다 |
| `GameWorld`, `GameRules`, `PlayerState`, `WorldSnapshot`, `MovementInput`, `WorldPresentation`, `ArenaRenderer` | 동결 | A·B 모두 수정하지 않는다. B는 필요한 코드를 새 파일로 복사해 쓴다. v5 경로를 끊는 M2에서 A/B 합의 후 삭제 |

- 동결 파일이나 상대 소유 파일의 수정이 꼭 필요하면 상대에게 먼저 알리고 그 변경만 담은 별도 PR로 올린다.
- 새 클래스 이름 충돌을 막기 위해 B가 새로 만드는 클래스·검사 파일은 `Mvp` 접두사로 시작하고(예: `MvpGameModule`, `MvpGameScreen`), A는 이 접두사를 쓰지 않는다. 공통 타입은 위 표의 A/B 공동 파일뿐이다.
- B의 서버 게임 코드는 공통 타입과 B 파일만 참조한다. `GameProtocol`·`GameRules`의 상수(화면 720×420, 캐릭터 28px, 틱 50ms 등)는 B의 규칙 설정으로 옮긴다. B의 검사는 `run-m0.ps1`처럼 공통 파일과 B 파일만 컴파일해 `java.base`로 실행하는 B 전용 스크립트에 둔다.
- `run-m0.ps1`의 파일 목록은 공통 파일이 바뀔 때만 수정한다. PR 전에는 `run-m0.ps1`과 `run-security.ps1`을 실행한다.

```mermaid
flowchart LR
    A["A 방 실행부 / M0 검사 드라이버"] --> C["GameModule&lt;S&gt;"]
    T["StubGameModule"] -. 구현 .-> C
    B["B 실제 게임 모듈: M1"] -. 구현 .-> C
    C --> R["StepResult&lt;S&gt; / GameSnapshot"]
    R --> A
```

A는 상태 `S`를 보관하고 다음 호출에 넘긴다. 상태 필드 조회·수정은 B만 담당하고, 표시할 정보는 `snapshot`으로 받는다. 이 때문에 인증·전송 구현을 바꿔도 게임 모듈의 호출 계약은 유지된다.

- **모듈 인스턴스**: B의 구현은 경기 상태를 인스턴스 필드에 두지 않는다. A는 여러 방에서 한 인스턴스를 공유할 수 있다. 무작위 값이 필요하면 시드를 `S`에 둔다. 같은 `S`에 대한 호출은 A가 방 실행 순서 안에서만 한다.
- **경기 구성**: A는 구성 지점(서버 시작 코드)에서 B의 모듈과 `MatchPlan`을 함께 받는다. 스테이지 수·정의를 바꿀 때 B는 자기 `MatchPlan` 값만 바꾸고 A의 방 실행부는 바뀌지 않는다.
- **형식 검사**: 공통 record는 생성 시 CONTRACT 3·4절의 ID·사유 형식을 검사한다. B의 값이 형식을 어기면 드라이버 검사에서 바로 실패하고, M2의 Codec 연결 때 처음 드러나지 않는다.

클라이언트에서는 A가 `GameScreen`을 호출하고 B가 구현한다. B의 화면은 `enterRoom`으로 받은 자기 `playerId`와 `GameInputSink`만 사용하며, A는 sink 호출에 `requestId`·방·경기·스테이지 ID를 붙여 전송한다. M1 동안 A는 빈 화면의 임시 `GameScreen`으로, B는 가짜 sink와 직접 만든 `VerifiedSnapshot`·`LobbySnapshot`으로 각자 검사한다.

## 2. SOLID 적용 범위

| 원칙 | M0의 선택 |
|---|---|
| 단일 책임(SRP) | 게임 계산은 모듈, 호출 순서는 드라이버, 공개 데이터는 record로 분리한다. |
| 개방·폐쇄(OCP) | 다른 `GameModule<S>` 구현을 생성자에 전달한다. 드라이버에 구현별 분기를 추가하지 않는다. |
| 리스코프 치환(LSP) | 입력 거절 시 상태 보존·빈 이벤트, 종료 이벤트 중복 금지, 틱 순서를 계약으로 명시한다. 다른 상태 타입의 모듈을 같은 드라이버에 연결하는 검사도 둔다. 실제 B 게임 규칙의 적합성은 M1에서 별도 검사한다. |
| 인터페이스 분리(ISP) | 게임 경계에는 start·handle·advance·abort·snapshot만 둔다. 경기 구성은 `MatchPlan`, 클라이언트 경계는 `GameScreen`·`GameInputSink`로 분리한다. 인증·저장 API를 넣지 않는다. 화면은 record 사본만 받는다. |
| 의존성 역전(DIP) | 드라이버는 구체적인 스텁이 아닌 `GameModule<S>`에 의존하고 생성자로 구현을 받는다. |

제네릭은 상태 타입 `S` 하나에만 사용한다. 공통 `GameState` 상속 계층, 각 record용 인터페이스, DI 프레임워크는 만들지 않는다. `GameInput`·`GameDomainEvent`는 합의된 종류를 표현하는 sealed 타입이다. 새로운 명령·이벤트 종류는 공통 계약 변경이며 A/B가 함께 검토한다.

## 3. 실행과 흐름

```powershell
.\FinalGame\test\run-m0.ps1
```

스크립트는 M0 소스와 검사 도구만 컴파일하고 `java --limit-modules=java.base`로 실행한다. 기존 v5 클래스, SQL 모듈은 필요하지 않으며 네트워크 접속도 하지 않는다. `GameScreen`의 Swing 타입은 컴파일에만 쓰고 실행에는 불러오지 않는다. 출력은 `FinalGame/build/m0-test-*/classes`에 둔다.

`run-security.ps1`은 서버 종료 검사에서 의도적으로 stderr 한 줄(`게임 루프 오류로 서버를 종료합니다`)을 출력한다. Windows PowerShell 5.1에서 `2>&1`로 감싸면 이 줄이 오류로 바뀌어 실패처럼 보이므로 리다이렉트 없이 실행한다.

`M0AcceptanceTest`가 그대로 실행 예제다. 최소 사용 형태는 다음과 같다. B의 모듈은 `StubGameModule` 자리에 자기 구현과 `MatchPlan`을 넣는다.

```java
var setup = StubGameModule.PLAN.setup("R1", "00000000000000000000000000000001",
        List.of("P1", "P2"), 0);
var driver = new GameModuleDriver<>(new StubGameModule(), setup);
driver.setReady("P1", true);
var startEvents = driver.setReady("P2", true);
driver.submit("P1", new GameInput.Attack(1, 0));
var firstStageEvents = driver.step();
for (int i = 0; i < 40; i++) { driver.step(); }
driver.submit("P2", new GameInput.Attack(0, 1));
var clearEvents = driver.step();
var finalView = driver.snapshot().orElseThrow();
```

준비 전에는 `snapshot()`이 비어 있고, 전원 준비 시 한 번만 `start`를 호출한다. 입력은 다음 `step`까지 보류하고 도착 순서대로 `handle` → `advance`를 수행한 뒤 결과를 반환한다. 시작 틱이 0이면 첫 공격은 틱 1, 다음 스테이지 시작은 틱 41, 마지막 공격은 틱 42에 확정된다. 시작 틱이 0이 아니어도 같은 간격을 유지한다.

스냅샷·설정·이벤트의 공개 목록은 복사해서 고정한다. 이전에 전달한 스냅샷을 후속 입력이 변경하지 않는다. `VerifiedSnapshot`은 A의 검증 후 전달 타입이며, record 생성 자체가 원본·해시 검증은 아니다.

### 단계 실행 예제의 범위

- 단계 실행은 단일 스레드·단일 경기에 한정한다. 종료 후 새 경기는 새 설정·드라이버로 실행한다.
- 스텁은 이동을 무시하고 공격 한 번에 몬스터 한 마리를 처치한다. 플레이어는 피해를 받지 않고 실패 판정도 없다. 실제 전투 품질을 검증하는 예제가 아니다.
- 진행 중 입력만 받아 전환·종료 중 입력을 보관하지 않는다. 오래된 `matchId`/`stageId`, `requestId`, 연결·정원 검증은 M1의 A가 구현한다.
- 드라이버는 예외를 호출자에게 전달한다. M1의 A는 게임 모듈 예외를 해당 경기의 취소로 격리한다.

## 4. 검증 기록

기준: `c795b8a`(M0) 위에 계약 v0.4의 착수 전 보완을 더한 `feat/m0-game-contract` 작업 트리. 기존 `FinalGame/.project` 변경과 제안서 사본은 M0 범위에 포함하지 않는다.

2026-11-06, Windows / OpenJDK 21.0.10, 로컬 실행. M0 검사 7개 그룹이 통과했다.

1. 준비·준비 취소·한 번만 시작
2. 입력 대기열·중복 처치 방지·40틱 전환·최종 클리어
3. 전투·전환 중 취소와 종료 후 상태 유지
4. 입력값·ID·사유 형식 검사, 거절 시 상태 유지, `MatchPlan`의 스테이지 수 적용
5. 설정·이벤트·스냅샷·대기방의 읽기 전용 목록
6. 다른 상태 타입의 게임 모듈로 교체와 입력 순서
7. 한 모듈 인스턴스를 두 방이 공유할 때 상태·틱·취소 격리

같은 작업본에서 수행한 검사:

| 명령 | 결과·범위 |
|---|---|
| `.\FinalGame\test\run-m0.ps1` | 7개 그룹 통과. M0 독립 컴파일·결정적 단계 실행 |
| `.\FinalGame\test\run-security.ps1` | 배포 설정 3개 그룹·보안 17개 그룹 통과. 전체 소스 컴파일, 기존 v5의 로컬 TLS·Swing 포함 |
| `.\FinalGame\test\run-prototype.ps1 -ModelOnly` | 통과. 기존 게임 모델·원장·충돌·입력 검증. 이 명령의 TLS·GUI 경로는 실행하지 않음 |
| `.\FinalGame\test\run-presentation.ps1` | 통과. 기존 보간·키 입력·실제 로컬 TLS 서버의 갱신 주기 |

모든 컴파일은 `--release 21 -Xlint:all -Werror`를 사용했다. 보안·표시 검사의 최초 일반 샌드박스 실행은 로컬 소켓 권한으로 중단됐고, 권한을 확보한 동일 명령의 재실행으로 위 결과를 확인했다. 출력·증거 파일은 무시되는 `FinalGame/build/` 아래 각 검사 폴더에 남긴다.

M0 결과는 T01~T20 전체 통과, 실제 v6 두 명 플레이, Railway 동작의 증거가 아니다.

## 5. 다음 작업

- A: `StubGameModule`과 `StubGameModule.PLAN`으로 M1의 방 실행부·v6 Codec·임시 인증을 구현한다. `GameClientPanel`에서 게임 화면을 떼어 `GameScreen`·`GameInputSink`로 연결한다.
- B: `GameModule<자신의 상태 타입>`과 `MatchPlan`을 `Mvp*` 새 파일로 구현해 드라이버에 연결한다. 동결된 `GameWorld`·`MovementInput`에서 필요한 코드를 복사해 전투·짧은 입력 보존·두 스테이지를 만든다. 화면은 `GameScreen` 구현으로 만든다.
- 공통 타입은 공동 변경한다. 1절의 담당 파일을 나눠 작업하고 M2에서 실제 구현을 연결한다.

이번 주차 최종 범위에는 실제 회원가입·로그인·방 선택이 포함된다. M0 완료와 이번 주차 전체 구현 완료는 구분한다.
