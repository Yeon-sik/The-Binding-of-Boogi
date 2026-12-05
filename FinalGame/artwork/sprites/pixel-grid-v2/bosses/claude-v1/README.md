# 친절한 조언자 CLAUDE — 정면 대기 도트

[2페이즈 에셋](phase2/README.md)에 변신, 새 외형의 부유·이동·공격과 앞뒤로 분리한 종이 레이어를 담았습니다. 별 머리의 균열, 밝은 세로 동공과 벌어진 망토 안의 붉은 중심부를 표현했습니다.

기존96×96 초안을128×128로 다시 만들었습니다. 빛바랜 별 머리와 검은 외눈, 길게 늘어진 망토와 손, 찢어진 대화창 일곱 장을 표현합니다. 머리·망토 비율은 승인된 시안을 기준으로 하고, 천의 명암 덩어리·문장 표시·눈과 손가락을 최종 격자에서 다듬었습니다. 공통 게임색을 포함한21색 팔레트 중20색을 사용합니다.

| 파일 | 용도 |
| --- | --- |
| `idle-front-128.png` | 원본128×128 투명 PNG, 정면 대기1장 |
| `idle-front-128-8x.png` | 정확한8배 확대,1024×1024 |
| `size-preview.png` | 플레이어64×64와 보스128×128을 같은3배율로 비교 |
| `source/idle-front.grid.txt` | 최종128줄×128문자 편집 원본, `.`은 투명 |
| `source/layout-128.grid.txt` | 시안 윤곽·겹침을128격자로 옮긴 초기 배치 |
| `source/concept-reference.png` | 승인된 외형 참고 시안 |
| `atlas.json` | 팔레트·기준점·파일 정보 |

일반 재출력은 최종 격자를 그대로 읽습니다.

```powershell
.\export-boss.ps1
```

`source/author-front.ps1 -RebuildMaster`는 초기 배치에서 명암 덩어리를 정리하고 일곱 대화창·동공·눈꺼풀·손가락·밝은 면을 다시 찍습니다. 수동 격자 수정 후에는 일반 재출력을 사용합니다. 내보내기는 크기·팔레트·완전 투명/불투명 알파·4픽셀 여백·바깥 테두리·픽셀 연결과 확대본의 동일 픽셀 크기를 검사합니다. 일반 재출력에서는 참고 이미지를 다시 축소하지 않습니다.

## 정면 부유

별 머리가 정면을 향한 채 위아래로 12픽셀을 오갑니다. 망토에 달린 일곱 장의 종이는 윗부분이 붙은 채 서로 다른 박자로 펄럭이며, 끝이 들릴 때 접힌 면과 그림자가 바뀝니다.

[부유 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/hover/hover-front-sheet.png)는 128×144 투명 프레임 16장을 4×4로 배치합니다. 왼쪽 위부터 가로 순서로 110ms씩 재생하면 1.76초마다 반복합니다. 기준점은 `(64, 132)`입니다. [부유 GIF](hover/hover-front-preview.gif) · [아틀라스](hover/atlas.json)

```powershell
.\hover\export-hover.ps1
```

## 정면 좌우 이동

머리는 정면을 바라보며 이동 방향으로 살짝 쏠립니다. 망토와 손끝은 뒤로 흐르고, 종이 일곱 장은 각자의 박자로 펄럭입니다.

[이동 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/glide/glide-front-sheet.png)는 128×144 투명 프레임 32장을 8×4로 배치합니다. 위 두 줄은 왼쪽, 아래 두 줄은 오른쪽 이동입니다. 각 방향은 왼쪽부터 가로 순서로 90ms씩 재생하며 1.44초마다 반복합니다. 부유 시트와 같은 기준점 `(64, 132)`를 사용합니다. [좌우 이동 GIF](glide/glide-front-preview.gif) · [아틀라스](glide/atlas.json)

```powershell
.\hover\export-hover.ps1 -Glide
```

## 정면 쪽지 세 갈래 공격

정면을 향해 떠 있는 자세에서 양손을 서서히 모읍니다. 외눈이 밝아지면서 손 사이의 찢어진 쪽지가 세 장으로 벌어집니다. 시작 후 870ms에 양팔을 한 번에 펼쳐 쪽지를 중앙과 좌우로 발사합니다. 망토에 붙은 종이 일곱 장은 준비 자세와 발사 중에도 서로 다른 박자로 접힙니다.

- [보스 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/attack/attack-front-sheet.png)는 128×144 투명 프레임 9장을 3×3으로 배치합니다. 총 1,370ms이며 기준점은 부유·이동과 같은 `(64, 132)`입니다.
- [예고 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/attack/charge-front-sheet.png)는 72×44 투명 프레임 9장을 보스 시트와 같은 순서로 배치합니다. 예고 프레임의 기준점 `(36, 22)`을 보스 프레임의 `(64, 76)`에 맞춥니다.
- [투사체](../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/attack/torn-note.png)는 24×18이며 기준점은 `(12, 8)`입니다. [아틀라스](attack/atlas.json)에 세 발의 시작 위치, 발사 방향, 프레임별 시간이 있습니다. [정면 공격 GIF](attack/attack-front-preview.gif)

Python과 Pillow가 있는 환경에서 `python attack/export-attack.py`로 시트와 GIF를 다시 만들 수 있습니다. 보스의 바탕은 부유 시트에서 읽고 팔, 외눈, 쪽지는 원본 크기의 픽셀 격자에서 그립니다.

## 외눈 광선

보스가 정면을 향한 채 외눈을 들어 빛을 모읍니다. 붉은 예고선이 510ms 동안 넓어지고, 시작 후 770ms에 몸이 낮아지면서 광선이 뻗습니다. 광선이 켜진 420ms 동안 팔이 서서히 내려오고, 마지막 빛이 가늘게 꺼지며 부유 자세로 돌아옵니다.

- [보스 시트](beam/beam-front-sheet.png)는 128×144 투명 프레임 12장입니다. 4×3 배열이며 총 1,710ms, 기준점은 `(64, 132)`입니다.
- [광선·예고 시트](beam/beam-effects-sheet.png)는 72×224 투명 프레임을 보스 시트와 같은 순서로 배치합니다. 프레임별 `origin`에 이펙트의 기준점 `(36, 15)`를 맞춥니다. 아틀라스에는 광선 시작·종료 시간과 최대 반폭 18픽셀을 적었습니다.
- [광선 GIF](beam/beam-front-preview.gif) · [아틀라스](beam/atlas.json)

### 4방향 조준

몸통은 정면을 보고, 별 머리는 아래·왼쪽·오른쪽·위 중 하나로 돌아갑니다. 고개가 반쯤 돌아가는 자세를 거쳐 정조준한 뒤 예고선을 표시합니다. 예고가 시작되면 눈 위치를 고정한 채 팔과 망토가 발사 충격에 반응합니다.

- [4방향 보스 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/beam/beam-4dir-sheet.png)는 128×144 프레임 48장입니다. 방향별 12장씩 4열×3행으로 배치하며, 위에서부터 아래·왼쪽·오른쪽·위 순서입니다.
- [4방향 광선·예고 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/beam/beam-4dir-effects-sheet.png)는 224×224 프레임을 같은 순서로 배치합니다. [4방향 아틀라스](beam/beam-4dir-atlas.json)의 `firstRow`에서 각 방향을 읽고, `effectAnchor`를 현재 프레임의 `eyeOrigins` 좌표에 맞춥니다. 발사 방향은 `aim`, 광선 길이는 190픽셀입니다.
- [4방향 광선 GIF](beam/beam-4dir-preview.gif)는 위쪽에 좌우, 아래쪽에 아래·위 조준을 보여줍니다. 방향마다 예고 510ms, 발사 420ms입니다.

`beam/source/`의 방향별 머리 격자는 반쯤 돈 자세와 정조준 자세를 순서대로 담습니다. 머리 격자의 왼쪽 위는 기본 몸통의 `(24, 0)`에 맞춥니다.

Python과 Pillow가 있는 환경에서 `python beam/export-beam.py`로 다시 출력할 수 있습니다.

## 양손 내려찍기

정면으로 뜬 채 양손을 천천히 들어 올립니다. 바닥에 원과 두 타격점이 표시되고, 시작 후 840ms에 주먹이 닿습니다. 충격에 망토 밑단이 접히면서 두 주먹 아래에서 불빛과 종잇조각이 솟습니다. 원형 충격파가 바깥으로 퍼지고 잔광이 가라앉으면 다시 떠오릅니다.

- [보스 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/slam/slam-front-sheet.png)는 128×144 투명 프레임 12장입니다. 4×3 배열이며 총 1,620ms, 기준점은 `(64, 132)`입니다.
- [바닥 이펙트 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/slam/slam-ground-sheet.png)의 칸은 104×80입니다. 위 3행에 바닥 예고·충격파, 아래 3행에 타격 불빛·파편을 담았습니다. 양쪽 모두 보스와 같은 프레임 번호를 사용하며, 각 칸의 `(52, 48)`을 보스의 기준점에 맞춥니다.
- [아틀라스](slam/atlas.json)에 600ms 예고, 530ms 충격파, 타격점 두 개와 반경 44픽셀을 적었습니다. [내려찍기 GIF](slam/slam-front-preview.gif)

두 주먹 사이에서 첫 파동이 터진 뒤 원형 파동이 네 갈래로 번집니다. `+`는 상하좌우, `X`는 대각선 네 방향입니다. 바깥쪽 세 줄이 100ms 간격으로 터지며, 중심을 포함해 패턴마다 13곳입니다. [두 패턴 GIF](slam/patterns/slam-wave-patterns-preview.gif) · [배치 아틀라스](slam/patterns/atlas.json)

[작은 파동 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/slam/patterns/slam-pulse-sheet.png)의 프레임은 56×64이며 기준점은 `(28, 34)`입니다. 첫 두 열은 예고, 다음 다섯 열은 파동입니다. 위 행은 바닥, 아래 행은 섬광과 종잇조각입니다. 폭발 좌표는 양손 사이의 `groundEffects.origin`에서 더하고, 재생 지연은 첫 타격 순간부터 잽니다.

Python과 Pillow가 있는 환경에서 `python slam/export-slam.py`로 양손 내려찍기와 두 파동 패턴을 다시 출력할 수 있습니다.

## 정면 피격

외눈이 좁아지며 짧게 번쩍이는 순간 별 머리가 살짝 들립니다. 망토와 종이가 뒤따라 흔들리고 외눈이 어두워지면서 부유 자세로 돌아옵니다. 128×144 투명 프레임 세 장을 50·60·70ms 순서로 표시하며 기준점은 `(64, 132)`입니다.

[피격 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/hit/hit-front-sheet.png) · [피격 GIF](hit/hit-front-preview.gif) · [아틀라스](hit/atlas.json)

Python과 Pillow가 있는 환경에서 `python hit/export-hit.py`로 다시 출력할 수 있습니다.

## 정면 사망

외눈이 짧게 번쩍이고 감기면 부유가 풀립니다. 망토 아랫부분의 쪽지부터 낱장으로 떨어지고, 별 머리가 왼쪽으로 기울며 어깨와 팔이 바닥에 내려앉습니다. 망토는 낮게 접히고 쪽지는 바닥에 흩어집니다.

128×144 투명 프레임 6장을 90·110·130·150·170·230ms 동안 순서대로 재생합니다. 기준점은 `(64, 132)`이고, 880ms 뒤에는 마지막 자세를 표시합니다. [스프라이트 시트](../../../../../assets/sprites/pixel-grid-v2/bosses/claude-v1/death/death-front-sheet.png) · [사망 GIF](death/death-front-preview.gif) · [아틀라스](death/atlas.json)

원본 격자는 `death/source/`에 있습니다. Python과 Pillow가 있는 환경에서 `python death/export-death.py`로 시트와 GIF를 다시 출력할 수 있습니다.
