# M0 확정과 A/B 작업 시작 안내

> 이 문서는 M0 확정 당시의 인계 기록이다. 초기 인증·방·클라이언트 구현은 [v6 기록](V6_CLIENT_LOBBY.md), 현재 실행은 [실행 안내](../RUN.md)를 참고한다. 아래의 “추가 예정” 표기는 M0 당시 상태다.

확정일: 2026-11-06. **이 문서를 처음 추가한 커밋을 A/B의 M0 공통 기준 커밋으로 사용한다.** 공통 계약은 [CONTRACT.md](CONTRACT.md) v0.4, 구현·검사 증거는 [M0_IMPLEMENTATION.md](M0_IMPLEMENTATION.md), 전체 진행 순서는 [MVP_PLAN.md](MVP_PLAN.md)를 따른다.

이 문서는 M0 확정 당시의 시작 안내다. 후속 B 구현·로컬 연습과 여러 방 스테이지의 계획은 [개발 문서 안내](README.md)에서 확인한다. 탐험 방·문·방문 회차의 공통 계약 확장 초안은 [DUNGEON_PLAN.md](DUNGEON_PLAN.md)에 있으며 아직 현재 v0.4의 실행 규칙이 아니다.

이번 주차 목표는 클라이언트 실행 → 회원가입·로그인 → 방 선택 → 대기실·두 명 준비 → 1·2스테이지 처치·클리어다. M0에서는 두 담당자가 독립적으로 개발·검사할 공통 경계를 확정했다. 실제 인증·방 실행부·B 게임·v6 통합 구현은 다음 작업이다.

## 1. 같은 기준에서 시작하기

각자의 작업 복사본에 M0 커밋이 전달된 뒤, 저장소 루트에서 기준 ID를 확인한다. 별도 PC에서는 먼저 이 커밋이 포함된 브랜치를 받아야 한다. 로컬 커밋 확정과 원격 공유는 별도다.

```powershell
$m0Commit = git log --diff-filter=A -1 --format=%H -- docs/M0_HANDOFF.md
if (!$m0Commit) { throw 'M0 기준 커밋을 먼저 받아야 합니다.' }
git show --no-patch --oneline $m0Commit
```

A와 B는 서로 다른 작업 복사본 또는 worktree에서 담당 명령 하나만 실행한다. 기존 변경 파일이 있다면 먼저 별도 보관하고, 같은 폴더의 브랜치를 서로 바꾸며 작업하지 않는다.

```powershell
# A의 작업 복사본
git switch -c feat/a-auth-room $m0Commit

# B의 작업 복사본
git switch -c feat/b-gameplay $m0Commit
```

시작 시 JDK 21 이상의 `java`·`javac`·`jdeps`를 준비하고 다음 공통 검사를 실행한다.

```powershell
.\FinalGame\test\run-m0.ps1
```

기대 결과는 M0 8개 그룹과 B 검사 스크립트 회귀 3건 통과다. 이 기준에는 계약 위반 모듈 11종 검출, 정상 전원 사망·실패 허용, B의 소켓 API 참조 검사가 포함된다.

## 2. 담당 경계

| 담당 | 구현할 기능 | 상대 구현 대신 사용할 것 |
|---|---|---|
| A | 회원가입·로그인·세션, 방 목록·입장·퇴장·준비, 방별 실행 순서, v6 송수신·검증, 게임 화면 연결 | `StubGameModule`·`StubGameModule.PLAN`, 빈 `GameScreen`, 인증된 참가자 예제 |
| B | 서버 이동·공격·피격·몬스터·스테이지·승패, `MatchPlan` 값, 게임 입력·화면 | `GameModuleDriver`·`GameModuleChecker`, 가짜 `GameInputSink`, 샘플 스냅샷 |

A는 경기 시작 후에도 입력을 B 모듈에 전달하고 이벤트·스냅샷을 검증·배포한다. 전투와 승패 판정은 B가 서버의 `GameModule<S>`에서 수행한다. 클라이언트 화면이 처치나 클리어를 확정하지 않는다.

공통 타입·검사 도구는 A/B 공동 소유다. 변경이 필요하면 계약·예제·검사를 함께 갱신한다. B의 새 클래스·검사 이름은 `Mvp`로 시작하고 A는 이 접두사를 사용하지 않는다. 기존 v5 파일의 상세 소유권과 동결 범위는 [M0 구현 문서 1절](M0_IMPLEMENTATION.md)에 있다.

## 3. A의 시작 지점

**첫 작업: 스텁 게임을 연결한 방 실행부에서 두 명 준비 시 `start`가 한 번만 호출되는 것을 검사한다.** 게임 개발과 실제 계정 구현을 기다리지 않고 방 흐름부터 확인할 수 있다.

먼저 읽을 기존 파일:

- [GameModule](../FinalGame/src/networkgame/game/api/GameModule.java), [MatchPlan](../FinalGame/src/networkgame/game/api/MatchPlan.java), [StubGameModule](../FinalGame/test/networkgame/game/api/StubGameModule.java): 게임 호출과 경기 구성.
- [LobbySnapshot](../FinalGame/src/networkgame/protocol/LobbySnapshot.java), [VerifiedSnapshot](../FinalGame/src/networkgame/protocol/VerifiedSnapshot.java): A가 생성·전달할 상태.
- [GameScreen](../FinalGame/src/networkgame/client/view/GameScreen.java), [GameInputSink](../FinalGame/src/networkgame/client/view/GameInputSink.java): 클라이언트 A/B 연결.
- [GameServer](../FinalGame/src/networkgame/server/GameServer.java), [ServerReceiver](../FinalGame/src/networkgame/server/ServerReceiver.java), [GameLoop](../FinalGame/src/networkgame/server/GameLoop.java), [GameClientPanel](../FinalGame/src/networkgame/client/legacy/GameClientPanel.java): 실제 연결 지점. 공통 계약 검사가 준비된 뒤 연결한다.

다음 이름은 **A가 새로 만들 파일의 제안이며 M0에는 아직 없다.**

| 순서 | 작업 단위 | 첫 완료 증거 |
|---|---|---|
| A1 | `RoomRuntime.java`와 `RoomModuleTest.java` | 가짜 참가자 두 명의 준비·준비 취소·중복 준비, 시작 한 번, 퇴장 취소 |
| A2 | `AuthService.java`, 계정 저장 경계 `UserStore.java`, `AuthModuleTest.java` | 메모리 저장소로 가입 성공·중복 가입 거절·로그인 성공·잘못된 비밀번호 거절 |
| A3 | 세션·방 목록·화면·v6 연결 | 인증된 참가자를 방에 연결하고 두 클라이언트가 스텁 경기를 완료 |

인증 서비스와 방 상태 관리를 `GameServer` 안에 함께 넣지 않는다. 인증 서비스는 계정 저장 경계를 통해, 방 실행부는 `GameModule<S>`를 통해 상대 책임을 호출한다. 검사에서 필요한 대역만 생성자로 전달하며 별도 프레임워크를 선행 조건으로 만들지 않는다.

인증 모듈과 단위 검사는 M0 직후 개발할 수 있다. 실제 인증을 임시 인증 대신 연결하는 시점과 종단 검증은 MVP 계획의 인계·통합 순서를 따른다. 같은 계정의 중복 로그인 거절은 세션 검사에 포함한다.

## 4. B의 시작 지점

**첫 작업: `MvpGameModule`을 드라이버에 연결하고, 실제 공격으로 첫 몬스터를 처치하는 순수 게임 검사를 만든다.**

먼저 읽을 기존 파일:

- [GameModule](../FinalGame/src/networkgame/game/api/GameModule.java), [MatchPlan](../FinalGame/src/networkgame/game/api/MatchPlan.java), [GameInput](../FinalGame/src/networkgame/game/api/GameInput.java), [GameDomainEvent](../FinalGame/src/networkgame/game/api/GameDomainEvent.java), [GameSnapshot](../FinalGame/src/networkgame/game/api/GameSnapshot.java): 구현·반환 계약.
- [GameModuleDriver](../FinalGame/test/networkgame/game/api/GameModuleDriver.java), [M0AcceptanceTest](../FinalGame/test/networkgame/game/api/M0AcceptanceTest.java): 준비·입력·틱·취소 실행 예제와 계약 검사.
- [GameWorld](../FinalGame/src/networkgame/game/legacy/GameWorld.java), [MovementInput](../FinalGame/src/networkgame/game/legacy/MovementInput.java), [ArenaRenderer](../FinalGame/src/networkgame/client/legacy/ArenaRenderer.java): v5 참고 코드. 원본은 동결하고 필요한 부분을 B의 새 파일로 옮긴다.

다음 이름은 **B가 새로 만들 파일의 제안이며 M0에는 아직 없다.**

| 순서 | 작업 단위 | 첫 완료 증거 |
|---|---|---|
| B1 | `MvpGameModule.java`, 자체 상태 타입, `MatchPlan PLAN`, `MvpGameModuleTest.java` | 첫 스테이지의 이동·공격·처치를 `GameModuleDriver`로 검사 |
| B2 | 두 스테이지·실패·취소·입력 초기화 | 같은 경기 ID로 1→2스테이지→클리어, 전원 사망 시 실패, 이탈 시 취소 |
| B3 | `MvpGameScreen.java`, `MvpGameScreenTest.java` | 가짜 sink로 입력 확인, 샘플 상태로 자기 캐릭터·스테이지·결과 표시 |

게임 모듈은 경기 상태를 자체 `S`에 두고 소켓·DB·Swing을 참조하지 않는다. 화면은 `GameScreen`을 구현한다. 실제 게임 상태를 화면용 스냅샷과 동일한 구조로 만들 필요는 없다.

M0 스텁은 공격 한 번으로 처치한다. B의 검사는 실제 피해량·발사 간격·명중 조건에 맞춰 입력과 기대 결과를 정한다. M0 예제의 공격 횟수를 그대로 실제 전투의 정답으로 사용하지 않는다.

## 5. 기능별 모듈 검사 방법

여기서 모듈 검사는 다른 기능의 화면·서버·DB를 띄우지 않고 해당 책임을 자동으로 검사하는 것이다. 실제 저장소·네트워크·화면 연결은 별도 통합 검사로 확인한다.

| 기능 | 검사 대상과 대역 | 필수 시나리오 | 실행 진입점과 M0 상태 |
|---|---|---|---|
| 공통 계약 | 스텁·드라이버·계약 검사기 | 시작·전환·클리어·취소·계약 위반·네트워크 의존 | `run-m0.ps1` **구현 완료** |
| 회원가입·로그인 | A의 인증 서비스 + 메모리 계정 저장소 | 가입, 중복 계정, 올바른/틀린 비밀번호, 없는 계정. 세션에서 중복 로그인 정책 추가 검사 | `AuthModuleTest`·`run-auth.ps1` **A가 추가 예정** |
| 방 | A의 방 실행부 + 인증된 참가자 예제 + 스텁 게임 + 가짜 송신 대상 | 정원, 입장·퇴장, 준비 취소, 시작 한 번, 경기 중 이탈, 두 방 격리, 이전 경기·스테이지 입력 거절 | `RoomModuleTest`·`run-room.ps1` **A가 추가 예정** |
| 게임 진행 | B의 실제 모듈 + `GameModuleDriver` | 이동·발사 제한, 충돌·체력, 처치 한 번, 스테이지 전환, 실패 우선, 종료 후 이벤트 금지 | `run-mvp-game.ps1` **실행기 완료**, `MvpGameModuleTest`는 **B가 추가 예정** |
| 게임 화면 | B의 `GameScreen` + 가짜 sink·스냅샷 | 자기 플레이어 구분, 입력 전달, 전환·종료·퇴장 시 초기화, 결과 표시 | 같은 B 실행기가 `Mvp*ScreenTest`를 headless Swing으로 실행. **검사 클래스는 B가 추가 예정** |

### 지금 실행할 수 있는 검사

저장소 루트에서 실행한다.

```powershell
.\FinalGame\test\run-m0.ps1
.\FinalGame\test\run-mvp-game.ps1
```

두 번째 명령은 `src/Mvp*.java`·`test/Mvp*.java`와 공통 코드만 컴파일하고 `Mvp*Test`의 `main`을 모두 실행한다. M0에는 B 구현 파일이 없어 공통 코드 컴파일만 통과한다. 이를 실제 게임 검사 통과로 기록하지 않는다.

현재 B 실행기에는 단일 검사 선택 옵션이 없다. 한 검사만 반복할 때는 Eclipse에서 해당 클래스의 `main`을 실행할 수 있다. 다만 IDE 실행에는 `jdeps` 검사가 포함되지 않으므로 공유 전에는 B 실행기를 다시 실행한다.

### A가 추가할 인증·방 검사 진입점

`run-auth.ps1`·`run-room.ps1`은 아직 실행 가능한 명령이 아니다. A는 각 모듈을 구현할 때 다음 규칙으로 함께 추가한다.

1. [build-common.ps1](../FinalGame/build-common.ps1)의 JDK 탐색과 독립 빌드 폴더 생성을 재사용한다.
2. 인증 검사는 인증·저장 경계·인증 검사 소스만, 방 검사는 방·공통 계약·스텁·방 검사 소스만 명시해 컴파일한다. 실제 B 구현과 기존 v5 전투 코드를 함께 요구하지 않는다.
3. 해당 검사 클래스의 `main`을 실행하고 assertion·컴파일 오류를 실패 종료로 반환한다. 검사 클래스가 없으면 성공으로 표시하지 않는다.
4. 준비·입력·틱·퇴장 순서는 검사 코드에서 직접 제어한다. 임의 `sleep`이나 UI 클릭으로 판정하지 않는다.

`GameModuleDriver`는 B 게임 모듈을 호출하는 검사 도구다. A의 실제 방 실행부를 대신하지 않으므로, 방 검사는 A가 만든 방 코드 자체를 대상으로 한다. 실제 계정 저장·서버 재시작 후 복원은 메모리 저장소 단위 검사와 별도로 수행한다.

## 6. 공유 전 검사와 통합 완료 조건

작업한 모듈의 독립 검사 후 공통 계약과 기존 통신 회귀를 확인한다.

```powershell
.\FinalGame\test\run-m0.ps1
.\FinalGame\test\run-security.ps1
```

B는 `run-mvp-game.ps1`도 실행한다. 기존 게임·표시 경로에 영향을 주면 `run-prototype.ps1`과 `run-presentation.ps1`을 실행한다. M0 확정 전에는 이 다섯 진입점을 모두 확인했으며 결과는 [검증 기록](M0_IMPLEMENTATION.md)에 있다.

M2에서는 A의 방 실행부에 B의 실제 모듈·`MatchPlan`·화면을 연결한다. 최종적으로 같은 PC의 서로 다른 두 계정이 로그인 → 같은 방 선택 → 준비 → 1·2스테이지 처치 → 클리어까지 진행해야 이번 주차 범위가 완료된다. 각 모듈 검사 통과만으로 전체 연결 완료를 선언하지 않는다.
