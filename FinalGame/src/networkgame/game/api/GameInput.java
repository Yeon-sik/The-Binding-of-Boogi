package networkgame.game.api;

// 전투 모듈이 받는 입력의 두 가지 형태를 정의한다. Move는 정지를 표현할 수 있고 Attack은 상하좌우 한 방향을 요구한다.
/** 전송 문자열과 requestId 검증은 A의 책임이며, 게임에는 이 두 입력만 전달한다. */
public sealed interface GameInput {
    record Move(int dx, int dy) implements GameInput {
        public Move {
            if (dx < -1 || dx > 1 || dy < -1 || dy > 1) {
                throw new IllegalArgumentException("Movement axes must be -1, 0 or 1");
            }
        }
    }

    record Attack(int dx, int dy) implements GameInput {
        public Attack {
            if (!((dx == -1 || dx == 1) && dy == 0
                    || dx == 0 && (dy == -1 || dy == 1))) {
                throw new IllegalArgumentException("Attack requires one cardinal direction");
            }
        }
    }
}
