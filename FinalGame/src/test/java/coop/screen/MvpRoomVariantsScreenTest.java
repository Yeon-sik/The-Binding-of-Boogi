import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/** 구멍 47종의 원본 픽셀과 실제 연습 화면의 특징 방을 확인한다. */
public final class MvpRoomVariantsScreenTest {
    private MvpRoomVariantsScreenTest() { }

    public static void main(String[] args) throws Exception {
        Path output=Files.createTempDirectory(Files.createDirectories(Path.of("build/rooms")),"screens-");
        SwingUtilities.invokeAndWait(() -> {
            try { pitTiles(); gallery(output); }
            catch(Exception error) { throw new AssertionError(error); }
        });
        System.out.println("ALL ROOM VARIANT SCREEN TESTS PASSED: forty-seven native pit joins, themed room practice and layout switching");
        System.out.println("ROOM_ARTIFACTS="+output.toAbsolutePath());
    }

    private static void pitTiles() throws Exception {
        var assets=(Files.isDirectory(Path.of("FinalGame/assets"))?Path.of("FinalGame/assets"):Path.of("assets")).toAbsolutePath();
        var source=ImageIO.read(assets.resolve("sprites/pixel-grid-v2/dungeon-room-v1/pit-tiles.png").toFile());
        String json=Files.readString(assets.getParent().resolve("artwork/sprites/pixel-grid-v2/dungeon-room-v1/pit-tiles.json"));
        var entries=Pattern.compile("\"(\\d+)\"\\s*:\\s*\\[(\\d+),\\s*(\\d+)\\]").matcher(json);
        var art=new MvpSprites().pitArt();
        int[][] neighbors={{0,-1},{1,0},{0,1},{-1,0},{1,-1},{1,1},{-1,1},{-1,-1}};
        int count=0;
        while(entries.find()) {
            int mask=Integer.parseInt(entries.group(1)),col=Integer.parseInt(entries.group(2)),row=Integer.parseInt(entries.group(3));
            var pits=new HashSet<MvpRoomGrid.Tile>(); var center=new MvpRoomGrid.Tile(9,5);pits.add(center);
            for(int bit=0;bit<8;bit++)if((mask&(1<<bit))!=0)pits.add(new MvpRoomGrid.Tile(9+neighbors[bit][0],5+neighbors[bit][1]));
            var actual=art.frame(pits,center); check(actual!=null,"A native pit frame exists for mask "+mask);
            for(int y=0;y<42;y++)for(int x=0;x<42;x++)check(actual.getRGB(x,y)==source.getRGB(col*42+x,row*42+y),"Pit joins preserve authored pixels");
            count++;
        }
        check(count==47,"All forty-seven authored masks are checked");
    }

    private static void gallery(Path output) throws Exception {
        var templates=new MvpRoomTemplate[]{MvpRoomTemplate.RAT_MAZE,MvpRoomTemplate.RAT_RUNWAYS,
            MvpRoomTemplate.CHICKEN_COOPS,MvpRoomTemplate.CHICKEN_COURTYARD,
            MvpRoomTemplate.NYANG_CROSSFIRE,MvpRoomTemplate.NYANG_BARRICADES,
            MvpRoomTemplate.PIT_BRIDGES,MvpRoomTemplate.PIT_ISLANDS};
        var image=new BufferedImage(1120,1380,BufferedImage.TYPE_INT_RGB);
        Graphics2D board=image.createGraphics();
        try {
            board.setColor(new Color(24,21,32));board.fillRect(0,0,1120,1380);
            board.setFont(new MvpSprites().font(14));
            for(int i=0;i<templates.length;i++) {
                var screen=new MvpGameScreen(new AtomicLong()::get,false);
                var session=new MvpLocalPreview.Session(screen,templates[i]);
                session.restart();session.setPaused(true);
                check(session.dungeon().currentRoom().template()==templates[i],"Practice opens the selected room with real actors");
                var root=screen.component();root.setSize(1120,630);layout(root);
                var frame=new BufferedImage(1120,630,BufferedImage.TYPE_INT_RGB);
                var g=frame.createGraphics();try{root.printAll(g);}finally{g.dispose();}
                ImageIO.write(frame,"png",output.resolve(templates[i].name()+".png").toFile());
                int x=i%2*560,y=i/2*345;
                board.setColor(new Color(239,218,180));board.drawString(templates[i].label(),x+14,y+21);
                board.drawImage(frame,x,y+30,560,315,null);
                session.selectTemplate(templates[(i+1)%templates.length]);
                check(session.dungeon().currentRoom().template()==templates[(i+1)%templates.length],"The room selector restarts into another real template");
                screen.leaveRoom();
            }
        }finally{board.dispose();}
        ImageIO.write(image,"png",output.resolve("rooms-gallery.png").toFile());
    }

    private static void layout(Container parent) {
        parent.doLayout();for(Component child:parent.getComponents())if(child instanceof Container nested)layout(nested);
    }
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
