import java.util.List;

/** 이동 스텝을 버리지 않고 장애물 경계까지 진행하는 서버 충돌 회귀 검사. */
public final class MvpRoomCollisionTest {
    private MvpRoomCollisionTest() { }

    public static void main(String[] args) {
        var template=MvpRoomTemplate.TWO_PILLARS;
        var room=MvpRoomGrid.DUNGEON;
        checkPosition(MvpRoomCollision.slide(template,room,177,90,16,0,28),182,90,true,false);
        checkPosition(MvpRoomCollision.slide(template,room,257,90,-16,0,28),252,90,true,false);
        checkPosition(MvpRoomCollision.slide(template,room,216,51,0,16,28),216,56,false,true);
        checkPosition(MvpRoomCollision.slide(template,room,216,131,0,-16,28),216,126,false,true);
        checkPosition(MvpRoomCollision.slide(template,room,177,90,400,0,28),182,90,true,false);
        checkPosition(MvpRoomCollision.slide(template,room,177,51,16,16,28),193,56,false,true);
        checkPosition(MvpRoomCollision.slide(template,room,177.25,90,12.5,0,28),182,90,true,false);
        serverContact();
        System.out.println("ALL ROOM COLLISION TESTS PASSED: four faces, swept contact, corners, fractional positions and real server wall sliding");
    }

    private static void serverContact() {
        var template=MvpRoomTemplate.TWO_PILLARS;
        var module=MvpGameModule.roomPractice(template);
        var driver=new GameModuleDriver<>(module,MvpGameModule.RANDOM_PLAN.setup("R1","2".repeat(32),List.of("P1","P2"),0));
        driver.setReady("P1",true);driver.setReady("P2",true);
        MvpDungeonTest.travel(module,driver,MvpDungeonMap.Direction.RIGHT);
        MvpItemsTest.moveTo(new MvpItemsTest.Rig(module,driver),"P1",191,104);
        for(int tick=0;tick<20;tick++){driver.submit("P1",new GameInput.Move(1,0));driver.step();}
        var contact=player(driver);
        check(contact.x()==182 && contact.y()>56 && contact.y()<126,"The real module reaches the pillar exactly");
        int startY=contact.y();
        for(int tick=0;tick<2;tick++){driver.submit("P1",new GameInput.Move(1,1));driver.step();}
        var sliding=player(driver);
        check(sliding.x()==182 && sliding.y()>startY,"Held diagonal input slides along the wall without pushing into it");
        driver.submit("P1",new GameInput.Move(-1,0));driver.step();
        check(player(driver).x()<182,"A direction change leaves the wall without a delayed release");
        check(!template.blocksMovement(player(driver).x(),player(driver).y(),28),"The server never overlaps a blocking tile");
    }

    private static GameSnapshot.Player player(GameModuleDriver<?> driver){return driver.snapshot().orElseThrow().players().getFirst();}
    private static void checkPosition(MvpRoomCollision.Slide result,double x,double y,boolean blockedX,boolean blockedY){
        check(Math.abs(result.x()-x)<0.00001 && Math.abs(result.y()-y)<0.00001
                && result.blockedX()==blockedX && result.blockedY()==blockedY,"Unexpected clipped position: "+result);
    }
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
