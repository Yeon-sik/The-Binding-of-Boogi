# 고정 일반방과 보스방 구현

고정 지도에 일반방과 보스방을 연결한 모드다. 처음에는 보스방에도 일반 몬스터를 사용했으며, 현재는 VS Code 보스의 전용 공격을 사용한다. 기본 로컬 연습의 무작위 지도와 별도로 유지한다.

2026-11-09에는 [최신 에셋 연결](ASSET_INTEGRATION.md)을 추가했다. 일반방 2는 흰 닭, 일반방 3은 상찌 이미지로 표시하며, 상상부기는 걷는 하체와 공격 팔을 합성하고 종이 탄환을 회전시킨다. 전투 판정과 아래 고정 지도는 유지한다.

2026-11-12에 v7 서버와 실제 게임 화면에 같은 고정 지도를 연결했다. 현재 기본 지도 생성과 내부 구조는 [던전 개발 계획](DUNGEON_PLAN.md)에 정리한다.

## 고정 지도 구성

스테이지는 2개이며 각 스테이지는 다음 같은 지도를 사용한다.

```text
[일반방 1] -- [일반방 2] -- [보스방]
                  |
              [일반방 3]
```

- 일반방 1에서 시작한다. 일반 추적 몬스터는 체력 40·접촉 피해 10이다. 보스방은 체력 400의 VS Code가 오류탄·내려찍기·휘두르기로 공격한다. [보스 구현](VSCODE_BOSS.md)
- 적이 살아 있으면 문이 잠긴다. 일반방의 적을 모두 처치하면 문만 열리고 스테이지는 계속된다.
- 열린 문의 중앙으로 WASD 이동하면 두 플레이어를 같은 다음 방으로 옮긴다. 같은 틱의 서로 다른 문 진입은 경기 참가자 순서로 한 번만 확정한다.
- 재방문한 방에서는 적이 다시 나오지 않는다. 체력과 사망 상태를 유지하고 총알·유지 입력·보간만 초기화한다.
- 오른쪽 위 미니맵은 현재 방·방문한 방·클리어한 방과 보스방을 구분한다. 지도는 코드에 수동 정의되어 있으며 매번 같다.
- 일반방 3은 선택 경로다. 보스를 처치한 뒤에도 다른 방을 탐험하고 돌아올 수 있다. 보스방 오른쪽 아래 계단 근처에서 `E`를 누르면 40틱 뒤 다음 스테이지로 이동하고, 마지막 스테이지의 계단에서는 전체 클리어를 확정한다.

## 실행

기본 v8 서버와 클라이언트는 무작위 던전을 사용한다. 두 계정으로 같은 대기실에 참가해 모두 준비하면 시작방에 들어간다. [실행 방법](../RUN.md)

서버 없이 무작위 던전을 연습할 때는 아래 명령을 실행한다.

```powershell
.\FinalGame\run-mvp-preview.ps1
```

이 PC에서는 Git에서 제외한 루트의 `B 게임 연습.cmd`를 더블클릭할 수도 있다. WASD 이동·방향키 공격, P1/P2 조작 전환, 재시작과 일시정지는 기존 연습 창과 같다.

## 코드 경계

| 파일 | 변경 내용 |
|---|---|
| `src/main/java/game/coop/dungeon/MvpDungeonMap.java` | 수동으로 정한 방 4개와 양방향 연결, 문 폭 |
| `src/main/java/game/api/GameSnapshot.java` | 현재 방, 방문 회차, 방문·클리어 목록의 읽기 전용 스냅샷 |
| `src/main/java/game/coop/view/MvpDungeonView.java` | 스냅샷과 고정 지도로 문 개폐와 미니맵을 계산 |
| `src/main/java/game/coop/combat/MvpGameModule.java` | `fixedRooms()` 모드의 방별 상태, 문 진입, 재방문, VS Code 보스 진행 |
| `src/main/java/game/coop/view/MvpGameScreen.java` | `showGame(...)`에서 방 상태를 받고, 방 변경 시 키·보간을 초기화 |
| `src/main/java/game/coop/view/MvpArenaRenderer.java` | 잠긴 문·열린 문·미니맵·보스방 표시 |
| `src/main/java/network/protocol/RoomCodec.java`, `src/main/java/server/rooms/RoomRuntime.java` | 개체와 방 상태를 같은 프레임으로 전달하고 현재 방문에 해당하는 입력을 반영 |
| `src/main/java/network/protocol/RoomMatchReplica.java` | 방문·클리어 목록과 원장, 직전 스냅샷과 현재 방문 회차를 검증 |
| `src/test/java/support/GameModuleDriver.java` | B의 사본을 읽는 `snapshot(reader)` 오버로드. 기존 검사 API 유지 |

고정 지도 회귀 검사에는 `MvpGameModule.fixedRooms()`와 `DUNGEON_PLAN`(`mvp-fixed-rooms-1`)을 사용한다. 모든 경기 상태는 각 `State`에 보관한다.

방을 처음 방문하거나 클리어하면 원장에 한 번씩 기록한다. 재방문 때는 스냅샷의 방문 회차가 증가한다. 서버는 현재 방 ID와 방문 회차가 일치하는 입력만 반영한다. [공통 계약](CONTRACT.md)

## 검사

```powershell
.\FinalGame\test\run-mvp-game.ps1
.\FinalGame\test\run-lobby.ps1 -Headless
.\FinalGame\test\run-weekly.ps1
.\FinalGame\test\run-m0.ps1
.\FinalGame\test\run-security.ps1
```

`MvpDungeonTest`의 고정 방 검사 6개 그룹은 다음을 확인한다.

1. 고정 연결의 왕복 가능·좌표 일치와 읽기 전용 지도.
2. 전투 중 문 잠금, 일반방 완료 후 문 해제, 없는 문·진입 위치 불일치 차단.
3. 선택 경로 이동, 재방문 시 무재생성, 체력·클리어 상태 유지, 입력·총알 초기화.
4. 두 참가자의 동시 문 진입에서 이동 한 번과 같은 목적지 확정.
5. VS Code 보스방, 처치 후 열린 계단을 통한 스테이지·전체 클리어, 경기 전체 개체 ID 유일성.
6. 취소 후 이동 불가와 같은 모듈을 공유하는 경기 간 지도 격리.

`MvpDungeonScreenTest`의 3개 그룹은 방 방문 회차 변경의 입력·보간 초기화와 오래된 부가 사본 거절, 실제 키 바인딩을 통한 탐험·보스방 왕복·계단 상호작용·2스테이지 완주, 석재 방 단독 연습을 확인한다. 문 잠금·해제, 일반방·보스방·계단·클리어의 실제 Swing PNG는 `build/mvp-dungeon-screen/`에 생성한다.

로컬 TLS에서 두 클라이언트의 방 이동, 선택 방 방문, 재방문 시 클리어 유지, 이전 방문 입력 거절, 두 스테이지 클리어, 결과 동기화를 검사한다. Swing 클라이언트는 실제 v8 스냅샷으로 방 HUD·미니맵·키 입력을 검사한다. Railway 확인 절차는 [배포 문서](../RAILWAY.md)에 있다.
