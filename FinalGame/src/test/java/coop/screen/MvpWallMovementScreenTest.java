/** 네트워크 없이도 재현되는 벽 앞 멈춤과 대각선 미끄러짐을 검사한다. */
public final class MvpWallMovementScreenTest {
    private MvpWallMovementScreenTest() { }

    public static void main(String[] args) {
        approach(MvpRoomTemplate.TWO_PILLARS,210,84);
        approach(MvpRoomTemplate.CHICKEN_COOPS,126,126);
        approach(MvpRoomTemplate.PIT_BRIDGES,168,84);
        diagonalAndTurn();
        System.out.println("ALL WALL MOVEMENT TESTS PASSED: exact wall and pit contact, stable held input, diagonal sliding and turning away");
    }

    private static void approach(MvpRoomTemplate template,int edgeX,int edgeY) {
        int startX=edgeX-28-5,y=edgeY+3;
        var player=new GameSnapshot.Player("P1",startX,y,6,6);
        var motion=new MvpLocalMotion(startX,y,player,MvpRoomGrid.DUNGEON,template,0,0);
        motion.input(1,0,0);motion.advance(50_000_000L);
        check(motion.x()==edgeX-28,"A five-pixel gap must be consumed instead of discarding the whole step: "+template+" x="+motion.x());
        for(int tick=2;tick<=40;tick++) {
            long now=tick*50_000_000L;
            motion.confirm(new GameSnapshot.Player("P1",edgeX-28,y,6,6),now);
            check(motion.x()==edgeX-28 && motion.y()==y,"Held movement remains stable at the same wall edge");
        }
    }

    private static void diagonalAndTurn() {
        var motion=new MvpLocalMotion(177,90,new GameSnapshot.Player("P1",177,90,6,6),MvpRoomGrid.DUNGEON,MvpRoomTemplate.TWO_PILLARS,0,0);
        motion.input(1,1,0);motion.advance(50_000_000L);
        check(motion.x()==182 && motion.y()>90,"A diagonal move reaches the wall and continues along it");
        motion.input(-1,0,50_000_000L);motion.advance(100_000_000L);
        check(motion.x()<182,"Turning away from a wall responds immediately");
    }

    private static void check(boolean condition,String message) { if(!condition)throw new AssertionError(message); }
}
