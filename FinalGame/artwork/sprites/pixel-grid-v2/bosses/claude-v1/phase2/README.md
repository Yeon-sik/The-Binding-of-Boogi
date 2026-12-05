# 클로드 보스 2페이즈

게임의 2스테이지 클로드 보스에 연결되어 있습니다. 체력 300 이하에서 변신하며, 쪽지 다섯 갈래·네 방향 광선·무작위로 시작하는 `+ → X` 또는 `X → +` 연속 내려찍기 및 앞뒤 종이 레이어를 사용합니다. 구현 규칙과 실행 방법은 [클로드 보스](../../../../../../../docs/CLAUDE_BOSS.md)에 정리했습니다.

갈라진 별 머리와 밝은 세로 동공, 벌어진 망토 안의 붉은 중심부를 표현했습니다. 종이 일곱 장이 몸 주위를 돌면서 각각 펄럭입니다. 본체는 128×144 투명 PNG 칸과 기준점 `(64, 132)`을 사용합니다.

| 모션 | 프레임과 시간 | 파일 |
| --- | --- | --- |
| 변신 | 12장, 1,700ms | [본체 시트](../../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/phase2/transition-sheet.png) · [GIF](transition-preview.gif) |
| 정면 부유 | 16장, 1,600ms 반복 | [시트](../../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/phase2/hover-sheet.png) · [GIF](hover-preview.gif) |
| 좌우 이동 | 방향별 16장, 각 1,440ms 반복 | [시트](../../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/phase2/glide-sheet.png) · [GIF](glide-preview.gif) |
| 쪽지 다섯 갈래 | 9장, 1,370ms | [시트](../../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/phase2/paper-attack-sheet.png) · [GIF](paper-attack-preview.gif) |
| 4방향 외눈 광선 | 방향별 12장, 각 1,710ms | [본체 시트](../../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/phase2/beam-4dir-sheet.png) · [효과 시트](../../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/phase2/beam-effects-sheet.png) · [GIF](beam-4dir-preview.gif) |
| 양손 내려찍기 | 12장, 1,620ms | [시트](../../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/phase2/slam-sheet.png) · [GIF](slam-preview.gif) |
| 짧은 피격 | 3장, 180ms | [시트](../../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/phase2/hit-sheet.png) · [GIF](hit-preview.gif) |

[정면 대기](idle-front.png)와 [4배 확대](idle-front-4x.png), [아틀라스](atlas.json)에 원본 크기와 재생 정보를 담았습니다. 변신 GIF는 변신 이후의 부유 모습을 이어서 보여줍니다.

## 종이 레이어

`orbit-back-sheet.png`와 `orbit-front-sheet.png`는 160×176 칸의 16프레임입니다. 기준점 `(80, 148)`을 본체 기준점에 맞추고 뒤쪽 종이, 보스, 공격 효과, 앞쪽 종이 순서로 그립니다. 부유·이동·공격 중에도 100ms마다 종이 프레임을 진행할 수 있습니다.

변신 중 종이는 `transition-orbit-back-sheet.png`와 `transition-orbit-front-sheet.png`의 12프레임을 본체와 같은 번호로 사용합니다. 망토에서 떨어진 종이가 바깥으로 펼쳐지는 위치를 담았습니다.

## 공격 좌표

쪽지 공격은 시작 후 870ms의 6번 프레임에서 `(64, 78)`을 중심으로 다섯 발을 내보냅니다. 아래 방향을 기준으로 왼쪽부터 −32·−16·0·16·32도입니다. 쪽지 투사체는 [기존 원본](../../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/attack/torn-note.png)을 사용합니다.

광선 시트의 방향 순서는 아래·왼쪽·오른쪽·위입니다. 각 방향의 `clips`에 프레임별 눈 위치와 회전한 효과의 기준점을 기록했습니다. 예고 구간부터 광선이 끝날 때까지 눈의 발사 위치가 고정됩니다.

내려찍기는 시작 후 840ms의 6번 프레임에서 양손이 닿습니다. [바닥 예고·충격파](../slam/atlas.json)와 [원형 파동의 +·X 배치](../slam/patterns/atlas.json)를 함께 사용합니다.

## 원본과 내보내기

`source/`의 머리·망토·종이 격자는 문자 하나가 실제 1픽셀입니다. 공통 팔레트로 그린 뒤 다음 명령으로 시트와 GIF를 다시 출력합니다.

```powershell
python export-phase2.py
```

내보내기는 본체와 종이 각각의 연결, 외곽선과 투명 여백을 검사합니다. 프레임의 시간과 좌표는 `atlas.json`에서 확인할 수 있습니다.
