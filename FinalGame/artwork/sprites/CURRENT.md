# 현재 사용 시안

배포용 PNG는 [실행 에셋](../../assets/sprites/pixel-grid-v2/)에 있습니다. 아래 경로를 기준으로 스프라이트를 내보내려면 [에셋 제작용 임시 폴더](../README.md)를 먼저 준비합니다.

캐릭터와 아이템의 최신 사용 파일은 `pixel-grid-v2/`에 있습니다.

- [방 문·사방 외벽](pixel-grid-v2/room-doors-v1/README.md)과 [미니맵·확대 지도](../ui/concepts/dungeon-map-v1/README.md)는 게임 화면에 연결되어 있습니다. Tab으로 미니맵·확대 지도를 전환하고 M으로 숨기거나 다시 표시합니다.
- 캐릭터 원본: `pixel-grid-v2/boogi-idle-64.png`
- 캐릭터 확대 미리보기 / Docs 삽입 파일: `pixel-grid-v2/boogi-idle-8x.png`
- 아이템 원본 20종: `pixel-grid-v2/items/`
- 아이템 시트 원본: `pixel-grid-v2/items-32-sheet.png`
- 아이템 확대 미리보기 / Docs 삽입 파일: `pixel-grid-v2/items-sheet-8x.png`
- 이동 이미지: `pixel-grid-v2/movement/` (4방향×4프레임, PNG 시트·개별 PNG·GIF)
- 팔 분리 공격: `pixel-grid-v2/attack-v1/` (공통 후드 윤곽·걷기 하체에 공격 팔 합성, 독립된 걷기/공격 주기와 클라이언트 연결, `move-attack-preview.gif`)
- [상상부기 피격](pixel-grid-v2/hit-v1/README.md)은 네 방향에서 움찔했다 돌아오는 64×64 프레임 3장씩을 제공합니다. 한 번에 220ms이며 투명 PNG 시트와 GIF가 있습니다.
- [상상부기 걷기 피격](pixel-grid-v2/hit-v1/README.md#걸으면서-맞는-모션)은 4방향의 보행 4단계에 맞춘 움찔 자세 2장씩을 제공합니다. 발의 주기는 계속 진행하며 붉은 점멸은 재생할 때 입힐 수 있습니다.
- [상상부기 짧은 피격](pixel-grid-v2/hit-v1/README.md#짧게-움찔하는-모션)은 게임의 실제 피격에 연결되어 있습니다. 4방향의 정지·보행에서 후드를 깊게 숙였다가 130ms 만에 자세를 회복하고, 장착 외형을 유지합니다.
- [전투 이펙트](pixel-grid-v2/paper-effects-v1/README.md)는 발사 바람·적 명중·벽 충돌·사거리 끝 낙하와 일반 몬스터 처치를 각각 8프레임으로 표시합니다. 처치 시 붉은 분사와 파편이 240ms 동안 퍼지고, 바닥 핏자국이 잠시 남았다가 흐려집니다. 보스는 기존 사망 모션을 사용합니다.
- 좀비화 프렌즈 정면 적 3종: `pixel-grid-v2/friends-monsters-v1/` (좀비 한성냥이·시든 상찌·뒤틀린 흰 닭, 각각 64×64 투명 PNG)
- 좀비 한성냥이 4방향 걷기 `pixel-grid-v2/friends-monsters-v1/hansung-nyang-walk-v1/` (64×64, 방향별 4프레임, 좌우 이동 시 정면을 보며 머리와 어깨가 함께 움직임)
- 좀비 한성냥이 입 공격 `pixel-grid-v2/friends-monsters-v1/hansung-nyang-spit-v1/` (방향별 4프레임, 좌우 이동 시 옆몸통 자세에서 정면 발사, 위로 이동 시 위쪽 발사)
- 뒤틀린 흰 닭 4방향 걷기: `pixel-grid-v2/friends-monsters-v1/white-chicken-walk-v2/` (초기 콘셉트의 좁은 머리·긴 목·봉합 눈과 흐린 눈, 깃털 보강·날개 윤곽 다듬기, 64×64×4방향×4프레임, 520ms·PNG 시트·GIF)
- 시든 상찌 네 발 질주: `pixel-grid-v2/friends-monsters-v1/sangchi-run-v5/` (64×64×4방향×4프레임, 쥐처럼 웅크린 등·낮은 머리·접힌 짧은 다리, 320ms·PNG 시트·GIF)
- 클로드 보스 정면 대기 시안: `pixel-grid-v2/bosses/claude-v1/` (128×128·20색 투명 PNG, 원본 픽셀 격자·8배 확대·플레이어와 같은 배율 비교)
- 클로드 보스 정면 부유와 좌우 이동은 `pixel-grid-v2/bosses/claude-v1/hover/`와 `glide/`에 있습니다. 128×144 투명 프레임으로 부유와 좌우 이동을 각각 16장씩 재생하며, 망토의 종이 일곱 장이 따로 펄럭입니다.
- [클로드 보스 정면 쪽지 공격](pixel-grid-v2/bosses/claude-v1/README.md#정면-쪽지-세-갈래-공격)은 양손을 모았다 펼쳐 쪽지를 세 갈래로 날립니다. 128×144 프레임 9장과 예고 시트, 24×18 투사체를 제공합니다.
- [클로드 보스 외눈 광선](pixel-grid-v2/bosses/claude-v1/README.md#4방향-조준)은 정면에서 고개를 돌려 네 방향으로 조준합니다. 방향별 128×144 프레임 12장과 광선·예고 시트, 프레임별 눈 좌표를 제공합니다.
- [클로드 보스 양손 내려찍기](pixel-grid-v2/bosses/claude-v1/README.md#양손-내려찍기)는 두 주먹 사이를 중심으로 `X` 또는 `+` 모양으로 원형 파동이 퍼집니다. 보스 128×144 프레임 12장과 작은 파동 시트, 배치 좌표를 제공합니다.
- [클로드 보스 정면 피격](pixel-grid-v2/bosses/claude-v1/README.md#정면-피격)은 외눈이 번쩍이고 별 머리가 짧게 들렸다 돌아오는 128×144 프레임 3장을 180ms 동안 표시합니다.
- [클로드 보스 정면 사망](pixel-grid-v2/bosses/claude-v1/README.md#정면-사망)은 외눈이 꺼지고 쪽지가 낱장으로 떨어지며 망토가 바닥에 접히는 128×144 프레임 6장을 880ms 동안 표시합니다.
- [클로드 보스 2페이즈](pixel-grid-v2/bosses/claude-v1/phase2/README.md)는 변신, 부유·좌우 이동·쪽지 발사·4방향 광선·내려찍기·피격 시트와 앞뒤로 분리한 종이 레이어를 제공합니다. 게임의 2스테이지 보스에 연결했으며 체력이 절반이 되면 변신합니다. [공격 규칙과 보스 연습](../../../docs/CLAUDE_BOSS.md)
- VS Code 보스 정면 대기 시안: `pixel-grid-v2/bosses/vscode-v1/` (128×128·21색 투명 PNG, 부서진 파란 로고·금 간 코드 창·케이블 팔다리, 원본 격자·8배 확대·크기 비교)
- VS Code 보스 정면 걷기는 `pixel-grid-v2/bosses/vscode-v1/walk/`에 있습니다. 144×144 프레임 16장, 1.76초 반복, 투명 PNG 시트와 GIF를 제공합니다.
- VS Code 보스 정면 오류탄 공격은 `pixel-grid-v2/bosses/vscode-v1/attack/`에 있습니다. 144×144 프레임 7장과 24×24 투사체, 발사 좌표를 제공합니다.
- [VS Code 보스 케이블 내려찍기](pixel-grid-v2/bosses/vscode-v1/README.md#정면-케이블-내려찍기)는 갈고리가 닿은 지점에서 상하좌우 중 한 방향으로 부채꼴 파동이 번집니다. 56×64 바닥 예고·충격파 시트, 네 방향의 배치 정보, GIF를 제공합니다.
- VS Code 보스 케이블 가로 휘두르기는 `pixel-grid-v2/bosses/vscode-v1/sweep/`에 있습니다. 144×144 정면 프레임 7장, 전방 바닥 예고 2장과 충격파 3장, 32×32 타격 스파크를 제공합니다.
- VS Code 보스 정면 피격은 `pixel-grid-v2/bosses/vscode-v1/hit/`에 있습니다. 모니터 점멸을 담은 144×144 투명 프레임 3장, 180ms 재생, 스프라이트 시트와 GIF를 제공합니다.
- VS Code 보스 정면 사망은 `pixel-grid-v2/bosses/vscode-v1/death/`에 있습니다. 화면이 꺼지고 몸통이 쓰러지는 144×144 투명 프레임 7장, 770ms 재생, 별도 스파크 시트와 GIF를 제공합니다.
- VS Code의 오류탄·내려찍기·휘두르기는 서버 공격 판정과 B 화면에 연결했습니다. 게임에서는 플레이어 위치로 패턴을 고릅니다. 내려찍기 예고는 0.9초, 휘두르기는 0.7초, 오류탄은 0.5초입니다. 보스는 1.5배, 오류탄은 36px·3발로 표시합니다. [구현과 보스 연습](../../../docs/VSCODE_BOSS.md)
- 메인 화면 버튼 시안: [메뉴 버튼 미리보기](../ui/concepts/buttons-v1/main-buttons-v1.png), [제작 스크립트](../ui/concepts/buttons-v1/render-buttons.ps1)
- [던전 바닥·벽·연결 벽돌·구멍](pixel-grid-v2/dungeon-room-v1/README.md)은 42×42 타일입니다. 바닥·벽·구멍은 게임 렌더러와 실행 리소스에 연결되어 있습니다. 구멍은 지상 이동을 막고 탄환은 통과시킵니다.
- [게임 HUD 시안](../ui/concepts/game-hud-v1/README.md)은 세로 등껍질의 가득 참·반 칸·빈 칸 체력 표시, 플레이어 패널·미니맵·아이템 슬롯·보스 체력바를 제공합니다.
- [바닥 금화와 드롭](pixel-grid-v2/pickups/gold-coin/README.md)은 42×42 금화와 착지·반동·정지로 이어지는 7프레임을 제공합니다.
- 팀 에셋 모음: [게임에셋 Notion](https://app.notion.com/p/40fc00a303dd8042b8f0d4d64e642cbe) (게시된 이미지·모션과 간단 설명)
- 팀 문서: [캐릭터·아이템 기획안](https://docs.google.com/document/d/1g3g8mEtyeSO_Hz8GBcw1hmtv-_-E4_cbR2sxGMdJYt0/edit?usp=drivesdk)

현재 캐릭터에는 HSU 글자가 없습니다. `source/`에는 재출력에 필요한 원본과 픽셀 격자가 있습니다.

한성냥이는 정면 몸통을 좁히고 양팔을 분리해 보이도록 다듬었으며, 옆모습 몸통 비율을 대기·걷기·입 공격에 맞췄습니다. 흰 닭은 초기 콘셉트의 정면을 `white-chicken-concept-v2/`에서 복원한 뒤 최신 모습을 `white-chicken-walk-v2/`의 네 방향에 적용했습니다. 원본 PNG와 GIF는 각 폴더의 격자에서 같은 픽셀 크기로 재출력합니다.
