# 개발 문서 안내

## 현재 작업과 다음 계획

- [방 배치 작성](ROOM_LAYOUTS.md): 문자 격자로 바닥·장애물·몬스터를 배치하고 한 방씩 실행하기.
- [VS Code 보스](VSCODE_BOSS.md): 오류탄·내려찍기·휘두르기의 공격 규칙, 이미지 연결과 보스 단독 연습.
- [클로드 보스](CLAUDE_BOSS.md): 쪽지·외눈 광선·내려찍기, 체력 절반 변신과 2페이즈 연습.
- [최신 에셋의 B 화면 연결](ASSET_INTEGRATION.md): 이동 중 공격 합성, 종이 탄환 회전, 흰 닭·상찌 이미지와 검사.
- [종이탄·처치 이펙트](../FinalGame/artwork/sprites/pixel-grid-v2/paper-effects-v1/README.md): 발사·명중·벽 충돌·낙하, 붉은 분사와 핏자국.
- [회복·획득·보호막 이펙트](../FinalGame/artwork/sprites/pixel-grid-v2/status-effects-v1/README.md): 상태 변화별 시트와 캐릭터를 따라가는 표시.
- [적 투사체 이펙트](../FinalGame/artwork/sprites/pixel-grid-v2/enemy-projectile-effects-v1/README.md): 한성냥이 침탄·VS Code 오류탄·클로드 쪽지의 발사와 충돌.
- [상상부기 코스튬 확장](COSTUME_EXPANSION.md)에서 계정 상점의 현재 동작과 이미지 분리 순서를 확인합니다.
- [여러 방 스테이지 개발 계획](DUNGEON_PLAN.md): 1스테이지 6~7개·2스테이지 8~9개 방, 문 이동·재방문·미니맵·특수 방과 A/B 작업.
- [고정 일반방과 보스방](FIXED_ROOMS_IMPLEMENTATION.md): 고정 지도 모드의 일반방 3개·보스방 1개, 문·재방문·미니맵과 검사.
- [B1 전투 모듈](B1_IMPLEMENTATION.md): 실제 이동·공격·몬스터 처치와 독립 검사.
- [B 게임 화면과 로컬 연습](B3_IMPLEMENTATION.md): `MvpGameScreen`, 서버 없는 실행 방법과 화면 검사.
- [MVP 진행 순서](MVP_PLAN.md): 두 스테이지 최소 통합 기준과 인계 검사.

기본 v8 서버와 클라이언트는 무작위 던전 2스테이지를 실행한다. 지도·문·몬스터와 보스 공격은 서버 상태를 두 클라이언트에 전달하며, 보스를 처치한 뒤 열린 계단으로 다음 스테이지에 진입한다. 현재 실행과 검사는 [실행 안내](../RUN.md)를 따른다. 가입·로그인과 대기실의 연결 기록은 [클라이언트 검증](V6_CLIENT_LOBBY.md)에 있다.

## 공통 계약과 M0 기준 기록

- [공통 계약](CONTRACT.md): 현재 Java 타입·게임 호출·입력·이벤트·스냅샷과 v8 전송의 기준.
- [M0 시작 안내](M0_HANDOFF.md): A/B 시작 지점, 담당 경계, 기능별 검사 방법.
- [M0 구현과 검사 기록](M0_IMPLEMENTATION.md): M0 당시 제공한 타입·스텁·검사기와 소유권·동결 규칙.

M0 문서의 당시 미구현 목록을 현재 진행 상태로 읽지 않는다. 후속 구현 내용은 B 구현 문서와 실제 코드를 함께 확인한다.
- [경기 아이템 20종](ITEMS.md): 개인 황금방 선택, 공유 상점, 능력치·특수 공격, 로컬 연습과 v9 전송.
