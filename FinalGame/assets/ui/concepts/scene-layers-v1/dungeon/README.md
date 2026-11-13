# 지하실 메뉴 레이어

모든 PNG는 기존 장면과 같은 558×314 캔버스를 사용한다. 각 이미지의 원점은 (0, 0)이다. 런타임은 아래 순서로 합성하고 기존 메모판, 쪽지, 제목, 버튼을 그 위에 올린다.

| 레이어 | 파일 |
|---|---|
| 배경 | `background.png` |
| 캐릭터와 조명 | `light.png`의 벽·바닥 빛, `boogi.png`와 `lamp.png`의 기본 그림, 각 `*-light.png`의 반투명 하이라이트 |
| 전경 | `foreground.png`의 책과 종이 |

전구는 서버가 로그인을 승인하면 켜지고, 연결이 종료되면 꺼진다. 전구가 꺼지면 조명 PNG 세 장을 빼고 그린다. 상상부기의 그림자는 캐릭터 레이어에 들어 있다.

`BoogiMenuArt`는 `boogi.png`와 `boogi-light.png`에서 왼쪽 2×2, 오른쪽 3×2의 밝은 점을 분리한다. 양쪽 반짝임을 검은 눈 안에서 움직이며, 조명 상태에 맞는 색으로 그린다.

`source/ambient-repair.png`는 내장 ImageGen으로 가려진 벽과 바닥을 복원한 뒤 원본 크기로 맞춘 이미지다. 캐릭터, 전등, 책과 종이의 실루엣은 조명이 켜진 원본 `source/lit-reference.png`에서 같은 좌표로 잘라냈다. 가려진 영역의 벽·바닥과 빛은 추정 복원이다.

저장소 루트에서 JDK 21 이상으로 실행하면 PNG를 다시 만든다.

```powershell
$scene = 'FinalGame/assets/ui/concepts/scene-layers-v1'
java (Join-Path $scene 'dungeon/source/ExportDungeonLayers.java') $scene
```

배경 복원에 사용한 프롬프트

> Use case: precise-object-edit. Asset type: empty unlit clean plate for an existing pixel-art Swing game menu. Image 1 is the exact edit target. Keep the same wide 558×314 composition and viewpoint, with every wall edge, stair, handrail, clock, ceiling pipe, doorway, and floor perspective at its exact original position. Remove only the right-side hooded mascot and its cast shadow, the hanging bulb and socket below its cable, the warm halo on the wall and the warm pool on the floor, and the notebook and crumpled paper in the lower foreground. Reconstruct the occluded wall and stone floor by continuing the adjacent masonry and seams in the existing navy, desaturated indigo and gray pixel palette. Keep the entire left wall especially unchanged. Use only crisp low-resolution pixel art, hard pixel edges, and dark neutral ambient lighting. Keep the full original canvas without crop, zoom, reframing, borders or padding. Output a single clean opaque background. No new objects, no text, no new decoration.
