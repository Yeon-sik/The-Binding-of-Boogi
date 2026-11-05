# M0 공통 기준점

M0는 A와 B가 상대의 실제 구현 없이 실행·검사할 수 있는 최소 계약이다. Java 21의 인터페이스·record·sealed 타입만 사용하며 현재 `FinalGame/src`의 단일 소스 폴더와 빌드 경로를 유지한다.

현재 제공하는 것은 공통 타입, 흐름 검사용 스텁, 한 틱씩 진행하는 테스트 드라이버다. 실제 전투·실패 판정, 계정·방·v6 Codec·원장·화면 연결은 M1 이후 작업이다. 현행 v5 클라이언트 실행 경로는 변경하지 않았다.

## 1. 소유권과 의존성

| 파일 (`FinalGame/` 기준) | 소유자 | 책임 |
|---|---|---|
| `src/GameModule.java` | A/B 공동 | 다섯 호출, 행위자·거절·취소 타입 |
| `src/MatchSetup.java`, `GameInput.java`, `StepResult.java` | A/B 공동 | 시작 설정·게임 입력·결과 |
| `src/GameSnapshot.java`, `GameDomainEvent.java` | A/B 공동 | 화면 사본·타입별 확정 이벤트 |
| `src/VerifiedSnapshot.java`, `LobbySnapshot.java` | A/B 공동, A가 생성 | 검증 후 전달할 봉투·대기방 사본 |
| `src/StubGameModule.java` | A의 검사 대역 | 게임 완료를 기다리지 않고 방 흐름 검사 |
| `test/GameModuleDriver.java` | A/B 공동 검사 도구 | 준비·입력 순서·틱·취소를 직접 제어 |
| `test/M0AcceptanceTest.java`, `run-m0.ps1` | A/B 공동 | M0 계약 회귀 검사·실행 예제 |
| 후속 A 방 실행부 | A | 인증·정원·방·요청 검증·큐·스레드·전송·예외 격리 |
| 후속 B 게임 구현 | B | 자기 상태 타입·규칙·스테이지·화면 |

```mermaid
flowchart LR
    A["A 방 실행부 / M0 검사 드라이버"] --> C["GameModule&lt;S&gt;"]
    T["StubGameModule"] -. 구현 .-> C
    B["B 실제 게임 모듈: M1"] -. 구현 .-> C
    C --> R["StepResult&lt;S&gt; / GameSnapshot"]
    R --> A
```

A는 상태 `S`를 보관하고 다음 호출에 넘긴다. 상태 필드 조회·수정은 B만 담당하고, 표시할 정보는 `snapshot`으로 받는다. 이 때문에 인증·전송 구현을 바꿔도 게임 모듈의 호출 계약은 유지된다.

## 2. SOLID 적용 범위

| 원칙 | M0의 선택 |
|---|---|
| 단일 책임(SRP) | 게임 계산은 모듈, 호출 순서는 드라이버, 공개 데이터는 record로 분리한다. |
| 개방·폐쇄(OCP) | 다른 `GameModule<S>` 구현을 생성자에 전달한다. 드라이버에 구현별 분기를 추가하지 않는다. |
| 리스코프 치환(LSP) | 입력 거절 시 상태 보존·빈 이벤트, 종료 이벤트 중복 금지, 틱 순서를 계약으로 명시한다. 다른 상태 타입의 모듈을 같은 드라이버에 연결하는 검사도 둔다. 실제 B 게임 규칙의 적합성은 M1에서 별도 검사한다. |
| 인터페이스 분리(ISP) | 게임 경계에는 start·handle·advance·abort·snapshot만 둔다. 인증·저장·화면 API를 넣지 않는다. 화면은 record 사본만 받는다. |
| 의존성 역전(DIP) | 드라이버는 구체적인 스텁이 아닌 `GameModule<S>`에 의존하고 생성자로 구현을 받는다. |

제네릭은 상태 타입 `S` 하나에만 사용한다. 공통 `GameState` 상속 계층, 각 record용 인터페이스, DI 프레임워크는 만들지 않는다. `GameInput`·`GameDomainEvent`는 합의된 종류를 표현하는 sealed 타입이다. 새로운 명령·이벤트 종류는 공통 계약 변경이며 A/B가 함께 검토한다.

## 3. 실행과 흐름

```powershell
.\FinalGame\test\run-m0.ps1
```

스크립트는 M0 소스와 검사 도구만 컴파일하고 `java --limit-modules=java.base`로 실행한다. 기존 v5 클래스, Swing, SQL 모듈은 필요하지 않으며 네트워크 접속도 하지 않는다. 출력은 `FinalGame/build/m0-test-*/classes`에 둔다.

`M0AcceptanceTest`가 그대로 실행 예제다. 최소 사용 형태는 다음과 같다.

```java
var setup = new MatchSetup("R1", "00000000000000000000000000000001", "mvp-1",
        List.of("P1", "P2"), List.of("stage-1", "stage-2"), 0);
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

기준: `4f1aa37`에서 만든 `feat/m0-game-contract`의 M0 작업 트리. 기존 `FinalGame/.project` 변경과 제안서 사본은 M0 범위에 포함하지 않는다.

2026-11-06, Windows / OpenJDK 21.0.10, 로컬 실행. M0 검사 6개 그룹이 통과했다.

1. 준비·준비 취소·한 번만 시작
2. 입력 대기열·중복 처치 방지·40틱 전환·최종 클리어
3. 전투·전환 중 취소와 종료 후 상태 유지
4. 입력값·참가자·설정 검사, 거절 시 상태 유지, 설정한 스테이지 수 적용
5. 설정·이벤트·스냅샷·대기방의 읽기 전용 목록
6. 다른 상태 타입의 게임 모듈로 교체와 입력 순서

같은 작업본에서 수행한 검사:

| 명령 | 결과·범위 |
|---|---|
| `.\FinalGame\test\run-m0.ps1` | 6개 그룹 통과. M0 독립 컴파일·결정적 단계 실행 |
| `.\FinalGame\test\run-security.ps1` | 배포 설정 3개 그룹·보안 17개 그룹 통과. 전체 소스 컴파일, 기존 v5의 로컬 TLS·Swing 포함 |
| `.\FinalGame\test\run-prototype.ps1 -ModelOnly` | 통과. 기존 게임 모델·원장·충돌·입력 검증. 이 명령의 TLS·GUI 경로는 실행하지 않음 |
| `.\FinalGame\test\run-presentation.ps1` | 통과. 기존 보간·키 입력·실제 로컬 TLS 서버의 갱신 주기 |

모든 컴파일은 `--release 21 -Xlint:all -Werror`를 사용했다. 보안·표시 검사의 최초 일반 샌드박스 실행은 로컬 소켓 권한으로 중단됐고, 권한을 확보한 동일 명령의 재실행으로 위 결과를 확인했다. 출력·증거 파일은 무시되는 `FinalGame/build/` 아래 각 검사 폴더에 남긴다.

M0 결과는 T01~T20 전체 통과, 실제 v6 두 명 플레이, Railway 동작의 증거가 아니다.

## 5. 다음 작업

- A: 스텁을 사용해 M1의 방 실행부·v6 Codec·임시 인증·클라이언트 타입 경계를 구현한다.
- B: `GameModule<자신의 상태 타입>`을 구현해 드라이버에 연결한다. 기존 `GameWorld`를 출발점으로 전투·두 스테이지를 만든다.
- 공통 타입은 공동 변경한다. 담당 파일을 나눠 작업하고 M2에서 실제 구현을 연결한다.

이번 주차 최종 범위에는 실제 회원가입·로그인·방 선택이 포함된다. M0 완료와 이번 주차 전체 구현 완료는 구분한다.
