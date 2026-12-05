/** 전송 문자열과 requestId 검증은 A의 책임이며, 게임에는 검증된 입력만 전달한다. */
public sealed interface GameInput {
    record BuyHeal() implements GameInput { }
    record BuyPotion() implements GameInput { }
    record UsePotion() implements GameInput { }
    record Interact() implements GameInput { }

    record Move(int dx, int dy) implements GameInput {
        // 이동 입력의 각 축이 -1부터 1 사이인지 확인한다.
        public Move {
            if (dx < -1 || dx > 1 || dy < -1 || dy > 1) {
                throw new IllegalArgumentException("Movement axes must be -1, 0 or 1");
            }
        }
    }

    record Attack(int dx, int dy) implements GameInput {
        // 공격 입력이 상하좌우 한 방향인지 확인한다.
        public Attack {
            if (!((dx == -1 || dx == 1) && dy == 0
                    || dx == 0 && (dy == -1 || dy == 1))) {
                throw new IllegalArgumentException("Attack requires one cardinal direction");
            }
        }
    }
}
