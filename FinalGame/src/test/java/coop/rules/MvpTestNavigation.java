import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;

/** 복잡한 방을 실제 입력으로 검사하는 테스트 전용 경로 안내. 게임에는 자동 조작을 추가하지 않는다. */
final class MvpTestNavigation {
    private record Search(int start, int[] previous, int[] distance) { }
    private MvpTestNavigation() { }

    static List<GameInput> combat(MvpRoomTemplate template, GameSnapshot.Player player, List<GameSnapshot.Monster> monsters) {
        int px=player.x()+14, py=player.y()+14;
        for (var enemy:monsters) {
            int dx=enemy.x()-px, dy=enemy.y()-py;
            boolean horizontal=Math.abs(dx)>=Math.abs(dy);
            if (Math.hypot(dx,dy)<470 && (horizontal?Math.abs(dy):Math.abs(dx))<=15
                    && !Double.isFinite(template.shotContact(px,py,horizontal?dx:0,horizontal?0:dy))) {
                return List.of(new GameInput.Move(0,0), new GameInput.Attack(horizontal?Integer.signum(dx):0,horizontal?0:Integer.signum(dy)));
            }
        }
        var search=search(template,px,py);
        int goal=-1, best=Integer.MAX_VALUE, aimX=px, aimY=py;
        for(int index=0;index<search.distance().length;index++) {
            if(search.distance()[index]==Integer.MAX_VALUE)continue;
            var tile=new MvpRoomGrid.Tile(index%19,index/19);
            for(var enemy:monsters)for(boolean horizontal:new boolean[]{true,false}) {
                int x=horizontal?tile.centerX():Math.clamp(enemy.x(),tile.x()+15,tile.x()+27);
                int y=horizontal?Math.clamp(enemy.y(),tile.y()+15,tile.y()+27):tile.centerY();
                int dx=enemy.x()-x, dy=enemy.y()-y;
                if((horizontal?Math.abs(dy):Math.abs(dx))>15||Math.hypot(dx,dy)<95||Math.hypot(dx,dy)>440)continue;
                if(Double.isFinite(template.shotContact(x,y,horizontal?dx:0,horizontal?0:dy)))continue;
                int cost=search.distance()[index]*100+(int)Math.hypot(dx,dy);
                if(cost<best){best=cost;goal=index;aimX=x;aimY=y;}
            }
        }
        if(goal<0) { throw new AssertionError("No reachable firing position in " + template); }
        return List.of(steer(player,search,goal,aimX,aimY));
    }

    static GameInput.Move moveTo(MvpRoomTemplate template, GameSnapshot.Player player, int x, int y) {
        var search=search(template,player.x()+14,player.y()+14);
        int goal=Math.clamp(y/42,0,10)*19+Math.clamp(x/42,0,18);
        if(search.distance()[goal]==Integer.MAX_VALUE) { throw new AssertionError("Destination is unreachable in " + template); }
        return steer(player,search,goal,x,y);
    }

    private static Search search(MvpRoomTemplate template,int px,int py) {
        int start=Math.clamp(py/42,0,10)*19+Math.clamp(px/42,0,18);
        int[] previous=new int[19*11], distance=new int[19*11];
        Arrays.fill(previous,-1); Arrays.fill(distance,Integer.MAX_VALUE);
        var pending=new ArrayDeque<Integer>(); pending.add(start); distance[start]=0;
        int[][] offsets={{0,-1},{1,0},{0,1},{-1,0}};
        while(!pending.isEmpty()) {
            int index=pending.removeFirst();
            for(int[] offset:offsets) {
                int x=index%19+offset[0], y=index/19+offset[1];
                if(x<0||x>=19||y<0||y>=11)continue;
                int next=y*19+x;
                if(distance[next]==Integer.MAX_VALUE&&template.playerAccessible(new MvpRoomGrid.Tile(x,y))) {
                    previous[next]=index; distance[next]=distance[index]+1; pending.addLast(next);
                }
            }
        }
        return new Search(start,previous,distance);
    }

    private static GameInput.Move steer(GameSnapshot.Player player,Search search,int goal,int aimX,int aimY) {
        int px=player.x()+14,py=player.y()+14,start=search.start(),next=goal;
        while(search.previous()[next]>=0&&search.previous()[next]!=start)next=search.previous()[next];
        int targetX=next==start?aimX:next%19*42+21, targetY=next==start?aimY:next/19*42+21;
        if(next!=start && next%19==start%19 && Math.abs(px-(start%19*42+21))>5) { targetX=start%19*42+21;targetY=py; }
        if(next!=start && next/19==start/19 && Math.abs(py-(start/19*42+21))>5) { targetX=px;targetY=start/19*42+21; }
        return new GameInput.Move(Math.abs(targetX-px)>5?Integer.signum(targetX-px):0,
                Math.abs(targetY-py)>5?Integer.signum(targetY-py):0);
    }

    static MvpRoomTemplate template(GameSnapshot game) {
        return game.dungeon()==null||game.dungeon().layout()==null ? MvpRoomTemplate.OPEN
                : MvpRoomTemplate.forCell(game.dungeon().layout().cell(game.roomVisit().roomId()));
    }
}
