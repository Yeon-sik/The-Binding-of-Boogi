# 좀비 한성냥이 — 4방향 걷기

정면·왼쪽·오른쪽·뒤쪽 이동에 **방향마다 64×64 투명 PNG 4장, 총 16프레임**을 사용합니다. 좌우 이동에서는 정면을 본 머리가 어깨를 따라 1픽셀씩 움직입니다. 턱과 어깨 사이를 두 픽셀 행으로 이어 발을 끌 때도 목 길이가 일정합니다.

정면과 뒤쪽 이동은 머리와 몸이 함께 체중을 옮기고 통과 자세에서 1픽셀 내려앉습니다. 뒤쪽에서는 붉은 가방과 후두부 봉합 자국이 보입니다.

| 파일 | 규격·용도 |
| --- | --- |
| `{front,left,right,up}-{0..3}.png` | 각각 64×64 투명 PNG, 방향별 개별 프레임 |
| `idle-left.png`, `idle-right.png`, `idle-up.png` | 추가한 3방향 정지 자세 |
| `walk-4dir-sheet.png` | 256×256 투명 PNG, 4행×4열 |
| `walk-4dir-sheet-4x.png` | 1024×1024, 정확한 4배 확대 시트 |
| `walk-4dir-preview.gif` | 576×576, 4방향 동시 반복 미리보기 |
| `walk-left.gif`, `walk-right.gif`, `walk-up.gif` | 각각 512×512, 방향별 반복 미리보기 |
| `walk-sheet.png`, `walk-sheet-8x.png`, `walk-preview.gif` | 디테일을 반영한 정면 전용 파일 |
| `atlas.json` | 정면 호환 정보와 `multiDirection`의 이동 방향·시선·좌표·시간·파일 |
| `source/{direction}-*.grid.txt` | 최종 64×64 픽셀 격자, 문자 하나가 1픽셀 |

시트 행은 **정면(front) → 왼쪽(left) → 오른쪽(right) → 뒤쪽(up)**, 열은 **내딛기 → 체중 통과 → 반대발 내딛기 → 체중 통과**입니다. 동시 GIF는 좌상 정면·우상 왼쪽·좌하 오른쪽·우하 뒤쪽입니다. 180·140·180·140ms, 한 주기 640ms로 반복합니다. 공통 기준점은 `(32, 58)`입니다. 움직임은 격자에 저장되어 있으므로 재생 중 별도 확대·축소나 회전을 적용하지 않습니다.

`export-walk.ps1`을 실행하면 격자를 그대로 읽어 PNG·시트·GIF를 재출력합니다. 회색 중간톤을 포함한 공통 20색 범위의 팔레트, 투명도 0/255, 외곽선·여백과 픽셀 연결을 검사합니다. 기본 내보내기로 격자를 다시 만들거나 자동 축소하지 않습니다.

내장 `image_gen` 참고 시안은 `source/motion-reference.png`와 `source/{left,right,up}-reference.png`입니다. 최종 사용 이미지는 위 PNG·GIF입니다. 정면 생성 프롬프트는 `source/prompts.json`, 추가 방향의 프롬프트와 동공 보정 기준은 `source/directions-prompts.json`에 있습니다.

MVP에서는 이동 방향에 따라 위 개별 PNG를 불러옵니다. 입으로 침을 뱉는 동작은 [정면 공격 시안](../hansung-nyang-spit-v1/README.md)에 있습니다.
