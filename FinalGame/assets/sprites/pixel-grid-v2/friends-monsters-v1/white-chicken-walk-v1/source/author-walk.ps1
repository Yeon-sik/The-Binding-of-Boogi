param()
$ErrorActionPreference='Stop'
Add-Type -TypeDefinition @'
using System;
using System.IO;
public static class AuthorTwistedChickenWalkV1 {
    sealed class G {
        public char[,] A=new char[64,64];
        public G(){for(int y=0;y<64;y++)for(int x=0;x<64;x++)A[x,y]='.';}
        public void Dot(int x,int y,char c){if(x<2||x>61||y<2||y>61)throw new Exception("Part outside safe canvas at "+x+","+y);A[x,y]=c;}
        public void Stamp(int x,int y,params string[] rows){for(int j=0;j<rows.Length;j++)for(int i=0;i<rows[j].Length;i++)if(rows[j][i]!='.')Dot(x+i,y+j,rows[j][i]);}
        public void Paint(int x,int y,params string[] rows){for(int j=0;j<rows.Length;j++)for(int i=0;i<rows[j].Length;i++)if(rows[j][i]!='.'&&"Flfgdtm".IndexOf(A[x+i,y+j])>=0)Dot(x+i,y+j,rows[j][i]);}
        public void Rows(int x,int y,int[] spans,char c){for(int j=0;j<spans.Length/2;j++)for(int i=spans[j*2];i<=spans[j*2+1];i++)Dot(x+i,y+j,c);}
        public void Line(int ax,int ay,int bx,int by,int w,char c){int n=Math.Max(Math.Abs(bx-ax),Math.Abs(by-ay));for(int i=0;i<=n;i++){int x=n==0?ax:ax+(int)Math.Round((bx-ax)*i/(double)n),y=n==0?ay:ay+(int)Math.Round((by-ay)*i/(double)n);for(int j=0;j<w;j++)for(int k=0;k<w;k++)Dot(x+k-w/2,y+j-w/2,c);}}
        public void Over(G p,int dx=0,int dy=0){for(int y=0;y<64;y++)for(int x=0;x<64;x++)if(p.A[x,y]!='.')Dot(x+dx,y+dy,p.A[x,y]);}
        public G Mirror(){var g=new G();for(int y=0;y<64;y++)for(int x=1;x<64;x++)g.A[64-x,y]=A[x,y];return g;}
        public void Contour(){var old=(char[,])A.Clone();for(int y=1;y<63;y++)for(int x=1;x<63;x++)if(old[x,y]!='.'&&(old[x-1,y]=='.'||old[x+1,y]=='.'||old[x,y-1]=='.'||old[x,y+1]=='.'))A[x,y]='K';}
        public void Save(string path){var rows=new string[64];for(int y=0;y<64;y++){var a=new char[64];for(int x=0;x<64;x++)a[x]=A[x,y];rows[y]=new string(a);}File.WriteAllLines(path,rows);}
    }
    sealed class Parts {public G Body=new G(),Head=new G(),Collar=new G();public int HeadEnd,NeckRoot;}
    static readonly int[] BodyShape={8,14,5,17,3,19,2,20,1,21,0,22,0,22,0,22,0,22,0,22,1,21,2,20,3,19,4,18,5,17,7,15,8,14};
    // Absolute row spans, y12..35: skull, jaw and neck form a single continuous silhouette.
    static readonly int[] FrontHeadNeck={31,35,28,37,26,39,25,40,25,41,25,41,26,41,26,40,27,40,27,39,28,39,28,38,29,37,29,37,29,36,29,36,29,36,29,36,29,36,29,36,29,36,28,37,28,37,28,37};
    static readonly int[] ProfileHeadNeck={40,44,37,46,35,47,34,48,34,49,34,49,35,49,35,48,35,47,36,47,36,46,36,45,36,44,36,43,36,42,35,42,35,41,34,41,34,40,33,40,33,39,32,39,31,38,31,38};
    static readonly int[] Bob={0,1,0,1};
    static readonly int[] ProfileHeadX={1,0,1,0};
    static G Read(string path){var rows=File.ReadAllLines(path);if(rows.Length!=64)throw new Exception("Expected 64 rows");var g=new G();for(int y=0;y<64;y++){if(rows[y].Length!=64)throw new Exception("Expected 64 columns");for(int x=0;x<64;x++)g.A[x,y]=rows[y][x];}return g;}
    static void Orb(G g,int x,int y){
        g.Stamp(x,y,"..KKK..",".KBBHK.","KBHHHSK","KHHKSSK","KHSKSSK",".KSSSK.","..KKK..");
        g.Line(x+3,y+6,x+3,y+11,3,'K');g.Line(x+3,y+7,x+3,y+10,1,'S');
    }
    static void RaisedWing(G g,int view){
        // Authored feather fan, shoulder seam and grip, instead of two thick line segments.
        var w=new G();
        w.Stamp(16,31,
            "..KKK........",
            ".KfffK.......",
            ".KfKSK.......",
            ".KFffK.......",
            ".KfflKK..KKK.",
            ".KffllKKKfFfK",
            ".KfffllffFFfK",
            "..KlfffNffflK",
            "..KlffgNfflNK",
            "...KlgffNglK.",
            "...KglgfNKK..",
            "....KglNK....",
            "......KK.....");
        if(view==0)g.Over(w);
        else g.Over(w.Mirror(),view==2?4:1,0);
    }
    static void FeatherBody(G g,int x,int y){
        g.Rows(x,y,BodyShape,'f');
        g.Paint(x+18,y+5,"..lll","..lll",".lllg","lllg.","llgg.","lgg..");
        g.Paint(x+1,y+10,"ll.............lll","lll...ll....llllll",".llllll....lllllll","..llllllllllllll.","...llllllllllll..","....gggggggggg...","......gggggg.....");
        // Broad chest light and a few joined feather edges, rather than isolated flecks.
        g.Paint(x+5,y+4,"...FFFF....","..FFFFFF...",".FFFFFFf...","..FFFFff...","...FFfff...","....fff....");
        g.Paint(x+4,y+10,"..lll........",".lfffll......","...fffg......","....lll......");
        g.Paint(x+7,y+13,".lll..lll.","..gg...gg.","...l....l.");
    }
    static void FoldedWing(G g,int x,int y){
        // One curved leading edge and three overlapping primary-feather tips.
        g.Paint(x,y,"...lll...","..lfffl..",".lfffffl.","lffffFfl.","lfffFfgl.",".lfffgl..","..lggl...","...gg....","....l....");
        g.Paint(x+3,y+5,"lll..",".lgg.","..lmg");
    }
    static void Comb(G g,int x,int y){
        g.Stamp(x,y,"...KK....","..KrrK...","KKKrrKK..","KrrrRrrK.",".KRRrrrK.","..KKRKK..","....K....");
    }
    static void Eye(G g,int x,int y,bool sewn){
        if(sewn)g.Stamp(x,y,"lmKml","mRKRm","llRml","flllf","fffff");
        else g.Stamp(x,y,"lmmml","mKKKm","KFFRK","mFFKm","flglf");
    }
    static void NeckVolume(G g){
        // Follow the shared silhouette so the cheek light and neck shade do not end in a bar.
        for(int y=22;y<=35;y++){
            int left=64,right=-1;
            for(int x=0;x<64;x++)if(g.A[x,y]!='.'){left=Math.Min(left,x);right=Math.Max(right,x);}
            if(right-left<5)throw new Exception("Neck too narrow at y"+y);
            g.Dot(left+1,y,'F');g.Dot(right-2,y,'l');g.Dot(right-1,y,'g');
        }
    }
    static void FacingNeck(G g,bool rear){
        // Only the frontal/rear neck, y24..32; head, collar and side-view parts stay shared.
        int[] spans=rear
            ?new[]{29,37,30,37,30,37,30,36,30,36,29,36,29,36,29,37,28,37}
            :new[]{29,37,30,37,30,36,30,36,30,36,29,36,29,36,29,36,28,37};
        for(int y=24;y<=32;y++)for(int x=24;x<=42;x++)g.A[x,y]='.';
        g.Rows(0,24,spans,'f');
        for(int row=0;row<9;row++){
            int left=spans[row*2],right=spans[row*2+1],y=24+row;
            g.Dot(right-1,y,'l');
            if(row<2)g.Dot(right-1,y,'g');
            if(row<3)g.Dot(right-2,y,'l');
            if(row<(rear?2:4))g.Dot(left+1,y,'F');
        }
        if(rear)g.Stamp(32,27,"R.","rR");
        else{
            g.Stamp(33,24,"rR","rR",".R");
            g.Stamp(32,29,"Rr",".R");
        }
    }
    static Parts Front(string source){
        // The old reference is identity-only. Clean parts replace overlapping face/feather pixels.
        Read(source);
        var p=new Parts();p.HeadEnd=22;p.NeckRoot=35;
        FeatherBody(p.Body,21,33);
        p.Body.Rows(39,35,new int[]{2,3,1,4,0,5,0,6,1,6,1,5,2,5,3,4},'f');
        FoldedWing(p.Body,35,37);
        p.Body.Paint(40,36,".lll..","lfffl.","lfffgl",".lffgl","..lgg.","...g..");
        Orb(p.Body,16,23);RaisedWing(p.Body,0);
        var h=p.Head;
        h.Rows(0,12,FrontHeadNeck,'f');
        h.Paint(39,15,"ll","lg","gm","gm","gg");
        h.Paint(29,13,"..FFFF..",".FFFFFF.","FFFFFFff");
        h.Paint(26,16,"lg.","gm.","gm.",".gm");
        h.Paint(27,20,"Flg..","FFlg.","ffg..");
        h.Paint(36,20,"FFfl","fflg",".lgm");
        NeckVolume(h);
        Comb(h,28,7);
        // Heavy lids, recessed sockets and a stitched scar replace the blank round stare.
        Eye(h,27,16,true);Eye(h,35,15,false);
        h.Stamp(31,20,".KbK.","KFFbK",".KcK.","..rR.");
        FacingNeck(h,false);
        for(int y=36;y<64;y++)for(int x=0;x<64;x++)h.A[x,y]='.';
        p.Collar.Stamp(27,33,"KKKK...KKKK","KHSSK.KSSSK","KSSSNHSSSSK",".KSSSNSSSK.","..KKKNKKK..");
        return p;
    }
    static Parts Right(bool sewn){
        var p=new Parts();p.HeadEnd=22;p.NeckRoot=35;
        FeatherBody(p.Body,20,33);
        FoldedWing(p.Body,24,37);
        p.Body.Paint(22,40,"ll..","ffl.","ffgl",".lgg","..lg");
        Orb(p.Body,46,25);RaisedWing(p.Body,2);
        var h=p.Head;
        h.Rows(0,12,ProfileHeadNeck,'f');
        h.Paint(38,13,"...FFFF.",".FFFFFF.","FFFFFFf.");
        h.Paint(35,17,"lff","lff",".lf","..f");
        h.Paint(41,20,"FFfl","Fflg",".lgm");
        NeckVolume(h);
        Comb(h,38,7);
        Eye(h,42,15,sewn);
        h.Stamp(47,19,"bKK...","bFFbK.","bbbKK.",".cKK..");
        h.Stamp(43,22,"rRK","rrK",".RK",".K.");
        h.Stamp(37,30,"R","r","R");
        // Neck-root overlap is supplied by the collar; no separate black cut through the torso.
        for(int y=36;y<64;y++)for(int x=0;x<64;x++)h.A[x,y]='.';
        p.Collar.Stamp(32,33,".KKKK.","KSSSSK","KSKSSK",".KKKK.");
        return p;
    }
    static Parts Back(){
        var p=new Parts();p.HeadEnd=22;p.NeckRoot=35;
        FeatherBody(p.Body,21,33);
        FoldedWing(p.Body,24,37);FoldedWing(p.Body,34,37);
        Orb(p.Body,43,24);RaisedWing(p.Body,3);
        var h=p.Head;
        h.Rows(0,12,FrontHeadNeck,'f');
        h.Paint(29,13,"..FFFF..",".FFFFFF.","FFFFFFf.");
        h.Paint(39,16,"ll","lg","gm","gm","g.");
        h.Paint(26,17,"llg.",".lgm","..gm");
        Comb(h,28,7);
        h.Paint(28,20,"lll...lll",".lgg.glgl","..ll.llg.","...lll...");
        NeckVolume(h);
        h.Stamp(33,20,"R.","rR","R.");
        FacingNeck(h,true);
        for(int y=36;y<64;y++)for(int x=0;x<64;x++)h.A[x,y]='.';
        p.Collar.Stamp(28,33,"KKKKKKKKK","KSSSSSSSK",".KKKKKKK.");
        return p;
    }
    static void Leg(G g,int hx,int hy,int kx,int ky,int fx,int floor,bool near){
        g.Line(hx,hy,kx,ky,3,'K');g.Line(kx,ky,fx,floor-2,3,'K');
        g.Line(hx,hy,kx,ky,1,near?'H':'S');g.Line(kx,ky,fx,floor-2,1,'S');
        bool planted=floor==58;
        if(planted)g.Stamp(fx-3,floor-2,".KKSKK.","KSSSSSK","KK.K.KK");
        else g.Stamp(fx-2,floor-2,".KKK.","KSSSK",".KKK.");
        if(near){int[] toes=planted?new[]{fx-2,fx,fx+2}:new[]{fx};foreach(int x in toes)if(g.A[x,floor-1]=='S')g.A[x,floor-1]='B';}
    }
    static G HeadPose(Parts p,int bodyY,int hx,int hy){
        var g=new G();
        for(int y=2;y<62;y++){
            double w=y<=p.HeadEnd?1:y>=p.NeckRoot+bodyY?0:(p.NeckRoot+bodyY-y)/(double)(p.NeckRoot+bodyY-p.HeadEnd);
            int ox=(int)Math.Round(hx*w,MidpointRounding.AwayFromZero),oy=(int)Math.Round(bodyY+(hy-bodyY)*w,MidpointRounding.AwayFromZero);
            for(int x=2;x<62;x++){int sx=x-ox,sy=y-oy;if(sx>=0&&sx<64&&sy>=0&&sy<64&&p.Head.A[sx,sy]!='.')g.Dot(x,y,p.Head.A[sx,sy]);}
        }
        return g;
    }
    static G Pose(Parts p,int d,int f){
        bool idle=f<0;int bodyY=idle?0:Bob[f],headX=idle?0:d==2?ProfileHeadX[f]:0;
        var g=new G();
        if(d==2){
            int[,] far={{28,56},{32,55},{34,58},{31,58}},near={{37,58},{34,58},{29,56},{33,55}};
            int fx=idle?30:far[f,0],fy=idle?58:far[f,1],nx=idle?36:near[f,0],ny=idle?58:near[f,1];
            Leg(g,29,48+bodyY,idle?29:30,53+bodyY,fx,fy,false);
            Leg(g,35,48+bodyY,idle?35:34,53+bodyY,nx,ny,true);
        }else{
            int[,] left={{27,58},{28,58},{30,56},{29,55}},right={{37,56},{36,55},{35,58},{36,58}};
            int lx=idle?28:left[f,0],ly=idle?58:left[f,1],rx=idle?36:right[f,0],ry=idle?58:right[f,1];
            Leg(g,28,48+bodyY,28,53+bodyY,lx,ly,d!=3);
            Leg(g,36,48+bodyY,36,53+bodyY,rx,ry,d==3);
        }
        g.Over(p.Body,0,bodyY);g.Over(HeadPose(p,bodyY,headX,0));g.Over(p.Collar,0,bodyY);
        // Open a single native cell at each hip into the leg core; avoid a detached black seam.
        int[] hips=d==2?new[]{29,35}:new[]{28,36};
        foreach(int x in hips)for(int y=48+bodyY;y<=50+bodyY;y++)if(g.A[x,y]!='.'&&g.A[x,y+1]!='.')g.A[x,y]='S';
        g.Contour();return g;
    }
    public static void Build(string root){
        var front=Front(Path.Combine(root,"identity-front.grid.txt"));var right=Right(false);var left=Right(true);var back=Back();
        string[] dirs={"front","left","right","up"};
        for(int d=0;d<4;d++){
            Parts p=d==0?front:d==1?left:d==2?right:back;int view=d==1?2:d;
            var idle=Pose(p,view,-1);if(d==1)idle=idle.Mirror();idle.Save(Path.Combine(root,"idle-"+dirs[d]+".grid.txt"));
            for(int f=0;f<4;f++){var a=Pose(p,view,f);if(d==1)a=a.Mirror();a.Save(Path.Combine(root,dirs[d]+"-"+f+".grid.txt"));}
        }
        Console.WriteLine("Authored 4 chicken idles and 16 walking frames on native 64x64 grids.");
    }
}
'@
[AuthorTwistedChickenWalkV1]::Build($PSScriptRoot)
