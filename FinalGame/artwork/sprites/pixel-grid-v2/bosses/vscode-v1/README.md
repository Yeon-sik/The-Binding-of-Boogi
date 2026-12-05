# 응답 없는 에디터 — VS Code 보스 정면 스프라이트

승인한 시안의 부서진 파란 리본 로고, 금 간 코드 창 몸통, 묶인 케이블 팔과 세 갈래 손을128×128로 옮겼습니다. 화면에는 세로 커서 하나와 코드 줄·빨간 오류선을 원본 픽셀 단위로 정리했습니다. 기존 캐릭터와 같은 실제1픽셀 단위를 사용하며 보스 캔버스는 플레이어64×64의 두 배입니다.

| 파일 | 용도 |
| --- | --- |
| `idle-front-128.png` | 원본128×128 투명 PNG, 정면 대기1장 |
| `idle-front-128-8x.png` | 보간 없는8배 확대,1024×1024 |
| `size-preview.png` | 플레이어와 보스를 같은3배율로 비교 |
| `source/idle-front.grid.txt` | 최종128줄×128문자 격자, `.`은 투명 |
| `source/layout-128.grid.txt` | 시안의 비율·실루엣·부품 겹침을 옮긴 초기 격자 |
| `source/concept-reference.png` | 승인한 외형 참고 시안 |
| `atlas.json` | 팔레트·기준점·파일 정보 |

```powershell
.\export-boss.ps1
```

일반 재출력은 최종 격자를 그대로 읽습니다. `source/author-front.ps1 -RebuildMaster`는 초기 격자에서 파란 면과 케이블 명암을 정리하고 커서·탭·아이콘·코드·오류선·화면 균열을 다시 작성합니다. 수동 격자 수정 후에는 일반 재출력을 사용합니다.

대기 이미지 내보내기는 128×128 크기, 팔레트, 알파, 4픽셀 여백, 테두리, 픽셀 연결, 커서 위치와 확대 배율을 검사합니다.

## 정면 걷기

코드 화면이 정면을 향한 채 디딘 발 쪽으로 쏠립니다. 양발이 번갈아 바닥을 짚고, 갈고리 손은 몸통이 움직인 뒤에 따라 흔들립니다.

[걷기 스프라이트 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/vscode-v1/walk/walk-front-sheet.png)는 144×144 투명 프레임 16장을 4×4로 배치합니다. 왼쪽 위부터 가로 순서로 110ms씩 표시하면 1.76초마다 반복됩니다. 기준점 `(72, 132)`과 자세별 좌표는 [atlas.json](walk/atlas.json)에 있습니다. [GIF 미리보기](walk/walk-front-preview.gif)는 3배율입니다.

```powershell
.\walk\export-walk.ps1
```

## 정면 오류탄 공격

화면의 오류선이 밝아지면서 양쪽 갈고리 손을 위로 끌어올립니다. 오류창이 켜지면 양팔을 아래로 크게 펴며 붉은 오류탄 한 발을 쏩니다.

144×144 정면 프레임 7장을 `attack/source/front-*.grid.txt`에서 출력합니다. 처음 네 자세를 800ms 동안 보여 준 뒤 다섯 번째 자세에서 80ms 동안 발사 동작을 표시합니다. 반동과 복귀까지 1,280ms입니다. 캐릭터 기준점은 `(72, 132)`, 발사점은 `(72, 82)`입니다. [스프라이트 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/vscode-v1/attack/attack-front-sheet.png) · [공격 GIF](attack/attack-front-preview.gif) · [24×24 투사체](../../../../../assets/sprites/pixel-grid-v2/bosses/vscode-v1/attack/error-shot.png) · [아틀라스](attack/atlas.json)

```powershell
.\attack\export-attack.ps1
```

## 정면 케이블 내려찍기

오른쪽 갈고리 손을 로고 옆까지 차례로 들어 올립니다. 손을 내려찍는 순간 몸통이 오른쪽 아래로 내려앉고 바닥에 붉은 스파크가 튑니다. 144×144 정면 프레임 7장 중 처음 네 자세에 800ms를 쓰고, 다섯 번째 자세에서 `(119, 127)`을 타격합니다. 타격 자세는 80ms, 전체 동작은 1,280ms입니다. 캐릭터 기준점은 `(72, 132)`입니다.

캐릭터 시트는 `slam/source/front-*.grid.txt`에서 출력합니다. 타격 효과는 `slam/source/impact.grid.txt`에서 출력한 32×32 투명 PNG이며, 타격 좌표에 효과 기준점 `(16, 21)`을 맞춥니다. [스프라이트 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/vscode-v1/slam/slam-front-sheet.png) · [공격 GIF](slam/slam-front-preview.gif) · [타격 효과](../../../../../assets/sprites/pixel-grid-v2/bosses/vscode-v1/slam/slam-impact.png) · [아틀라스](slam/atlas.json)

위·왼쪽 파동에는 왼쪽 갈고리의 타격점 `(24, 127)`을, 아래·오른쪽 파동에는 오른쪽 갈고리의 타격점 `(119, 127)`을 씁니다. 왼팔 자세는 원본과 같은 7프레임 타이밍과 발밑 기준점을 사용합니다. [왼팔 스프라이트 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/vscode-v1/slam/slam-left-arm-sheet.png)

바닥 예고는 각 폭발 지점에 반경 24픽셀의 원을 400ms씩 2프레임으로 표시합니다. 중심 섬광과 파편이 솟은 뒤 두 겹의 붉은 고리가 반경 8픽셀에서 24픽셀까지 퍼지며 사라집니다. 충격파 6프레임은 80ms씩 재생합니다. 두 시트는 56×64 투명 프레임을 가로로 배치합니다. 각 폭발 지점에 기준점 `(28, 34)`를 맞춥니다. [바닥 예고 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/vscode-v1/slam/slam-warning-sheet.png) · [충격파 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/vscode-v1/slam/slam-shockwave-sheet.png)

갈고리가 닿은 지점에서 선택한 방향으로 원형 파동이 부채꼴로 퍼집니다. 상·하·좌·우마다 바닥 예고와 파동의 위치가 일치합니다. 중심이 먼저 터지고, 바깥쪽으로 3곳·5곳·7곳이 100ms 간격으로 차례로 터집니다. [4방향 파동 GIF](slam/patterns/slam-wave-patterns-preview.gif) · [배치 아틀라스](slam/patterns/atlas.json)

아틀라스의 `variantByDirection`은 방향별 내려찍기 자세와 타격점(`impactPoint`)을 선택합니다. `patterns.fan`은 화면 아래쪽(`aim: [0, 1]`)을 향한 원본 배치입니다. 선택한 방향 벡터가 `(ux, uy)`이면 각 변위 `(dx, dy)`를 `(dx × uy + dy × ux, dy × uy − dx × ux)`로 돌린 뒤 타격점에 더합니다. 그 좌표에 예고, 파동, 판정 원을 함께 배치합니다. `delayMs`는 타격 순간부터 잽니다. Python과 Pillow가 있는 환경에서는 아래 명령으로 개별 시트와 4방향 GIF를 내보낼 수 있습니다.

```powershell
.\attack\export-attack.ps1 -Slam
python slam/patterns/export-patterns.py
```

## 정면 케이블 가로 휘두르기

왼쪽 갈고리 손을 바깥으로 빼고 돌려 800ms 동안 예고합니다. 다섯 번째 자세에서 왼손을 몸 앞쪽으로 뻗어 오른쪽까지 한 번 휘두릅니다. 오른손은 위로 당겨 두 손의 윤곽을 드러냅니다. 휘두르는 자세는 80ms이며, 팔을 거두는 동작까지 1,280ms입니다. 144×144 정면 프레임 7장을 사용하며 캐릭터 기준점은 `(72, 132)`입니다. [스프라이트 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/vscode-v1/sweep/sweep-front-sheet.png) · [공격 GIF](sweep/sweep-front-preview.gif)

전방 바닥 예고 2장은 400ms씩 표시합니다. 타격 뒤에는 붉은 충격파가 바닥에서 솟으며 화면 앞쪽으로 전진합니다. 두 번째 프레임에서 빛과 파편이 가장 높이 솟고 마지막 프레임에서 낮은 잔광으로 흩어집니다. 충격파 3장은 160ms씩 표시합니다. 168×88 투명 프레임을 가로로 배열하며 바닥 좌표 `(72, 127)`에 기준점 `(84, 18)`을 맞춥니다. 예고 폭은 154px이며 발밑 기준 앞쪽으로 56px까지 뻗습니다. 타격 프레임의 갈고리 끝 `(123, 115)`에는 32×32 스파크를 기준점 `(12, 17)`로 배치합니다. [예고 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/vscode-v1/sweep/sweep-warning-sheet.png) · [전방 충격파 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/vscode-v1/sweep/sweep-trail-sheet.png) · [타격 스파크](../../../../../assets/sprites/pixel-grid-v2/bosses/vscode-v1/sweep/sweep-flash.png) · [아틀라스](sweep/atlas.json)

```powershell
.\attack\export-attack.ps1 -Sweep
```

## 정면 피격

맞는 순간 정면 대기 자세에서 모니터 안쪽의 오류선과 코드 줄이 붉게 번쩍입니다. 화면의 빛이 잦아들면서 대기 화면으로 돌아옵니다. 144×144 투명 프레임 3장을 60ms씩 표시하며 캐릭터 기준점은 `(72, 132)`입니다. [스프라이트 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/vscode-v1/hit/hit-front-sheet.png) · [피격 GIF](hit/hit-front-preview.gif) · [아틀라스](hit/atlas.json)

```powershell
.\attack\export-attack.ps1 -Hit
```

## 정면 사망

깨진 모니터의 붉은 오류빛이 가느다란 선으로 줄며 꺼집니다. 다리와 케이블 팔이 접히면서 몸통이 오른쪽으로 기울고, 파란 로고가 따라 떨어집니다. 바닥에 닿을 때 작은 스파크가 튑니다. 144×144 투명 프레임 7장을 90·110·110·110·90·120·140ms 순으로 재생합니다. 기준점은 `(72, 132)`이며 재생이 끝나면 마지막 자세를 표시합니다. 스파크는 몸통 위에 같은 프레임 번호로 합성합니다. [스프라이트 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/vscode-v1/death/death-front-sheet.png) · [스파크 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/vscode-v1/death/death-sparks-sheet.png) · [사망 GIF](death/death-front-preview.gif) · [아틀라스](death/atlas.json)

```powershell
.\attack\export-attack.ps1 -Death
```
