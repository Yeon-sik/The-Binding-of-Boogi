param()
$ErrorActionPreference = 'Stop'
# Rebuild editable native grids from fixed-size parts. The exporter only reads grids.
Add-Type -TypeDefinition @'
using System;
using System.IO;
public static class SangchiNativePartsV3 {
    sealed class Grid {
        public char[,] P = new char[64,64];
        public Grid(){for(int y=0;y<64;y++)for(int x=0;x<64;x++)P[x,y]='.';}
        public void Dot(int x,int y,char c){if(x<2||x>61||y<2||y>61)throw new Exception("Part outside safe canvas");P[x,y]=c;}
        public void Rect(int x,int y,int w,int h,char c){for(int j=0;j<h;j++)for(int i=0;i<w;i++)Dot(x+i,y+j,c);}
        public void Shade(int x,int y,int w,int h,char c){for(int j=0;j<h;j++)for(int i=0;i<w;i++)if(P[x+i,y+j]!='.')Dot(x+i,y+j,c);}
        public void Stamp(int x,int y,params string[] rows){for(int j=0;j<rows.Length;j++)for(int i=0;i<rows[j].Length;i++)if(rows[j][i]!='.')Dot(x+i,y+j,rows[j][i]);}
        public void Rows(int x,int y,int[] edges,char c){for(int j=0;j<edges.Length/2;j++)for(int i=edges[j*2];i<=edges[j*2+1];i++)Dot(x+i,y+j,c);}
        public void Limb(int ax,int ay,int bx,int by,int cx,int cy,int width,char c){Line(ax,ay,bx,by,width,c);Line(bx,by,cx,cy,width,c);}
        public void Line(int ax,int ay,int bx,int by,int w,char c){int n=Math.Max(Math.Abs(bx-ax),Math.Abs(by-ay));for(int i=0;i<=n;i++){int x=n==0?ax:ax+(int)Math.Round((bx-ax)*(double)i/n);int y=n==0?ay:ay+(int)Math.Round((by-ay)*(double)i/n);Rect(x-w/2,y-w/2,w,w,c);}}
        public Grid Mirror(){var q=new Grid();for(int y=0;y<64;y++)for(int x=0;x<64;x++)q.P[64-x<64?64-x:0,y]=P[x,y];return q;}
        public Grid Outline(){var q=new Grid();for(int y=2;y<62;y++)for(int x=2;x<62;x++)if(P[x,y]!='.'){q.P[x,y]=P[x,y];if(P[x-1,y]=='.')q.P[x-1,y]='K';if(P[x+1,y]=='.')q.P[x+1,y]='K';if(P[x,y-1]=='.')q.P[x,y-1]='K';if(P[x,y+1]=='.')q.P[x,y+1]='K';}return q;}
        public void Save(string path){var rows=new string[64];for(int y=0;y<64;y++){var row=new char[64];for(int x=0;x<64;x++)row[x]=P[x,y];rows[y]=new string(row);}File.WriteAllLines(path,rows);}
    }
    // All phases share these head and torso silhouettes; only integer translation is allowed.
    static readonly int[] SideHead={5,11,3,13,2,14,1,15,0,15,0,15,0,15,0,15,0,15,1,16,1,16,2,15,3,15,4,14,6,12,8,10};
    static readonly int[] SideBody={7,15,4,18,2,20,1,21,0,21,0,21,0,21,0,21,1,20,2,19,4,17,6,15};
    static readonly int[] FrontHead={7,13,4,16,2,18,1,19,0,20,0,20,0,20,0,20,0,20,1,19,1,19,2,18,3,17,5,15,7,13};
    static void SideEar(Grid g,int x,int y,bool front){
        if(front)g.Stamp(x,y,"..VV..",".VVVo.",".Veeo.",".eeRo.",".eoRo.","..oo..","..o...");
        else g.Stamp(x,y,".VVo..","VVVoo.","VRooo.",".RRoo.","..Eoo.","..Eoo.","...oo.");
    }
    static void SideTail(Grid g,int x,int y){
        g.Stamp(x,y,"....eeeee.....","..eeeVVeee....",".eeeeeVVeee...","eeeeeeeVeeeE..","eRRReVVVVeeeE.","eRReeeeVeeeEEE",".EeeeeeeVeeEE.","..EEeeVVVeEE..","....EEEEEEE...",".......EE.....");
        g.Rect(x+11,y+5,4,2,'E');
    }
    static void SideFace(Grid g,int x,int y,bool dark){
        g.Rows(x,y,SideHead,'o');
        g.Shade(x,y+9,4,5,'E');g.Shade(x+3,y+13,11,3,'e');
        g.Stamp(x+4,y+3,"eee..",".ee..");
        g.Stamp(x+8,y+5,".EEEE.","EEEEEE","EEFFFE","EEFFFE",".EfFE.","..EE..");
        if(dark){g.Stamp(x+8,y+5,".EEEE.","EKKKKE","EKKrKE","EKKrKE",".EKKE.","..EE..");}
        g.Stamp(x+2,y+7,"RR.",".RR","..R");
        g.Stamp(x+10,y+12,".KKKK","KKFK.");
    }
    static Grid Side(int phase,bool dark){
        int[] bob={0,1,0,1};int dy=bob[phase];var g=new Grid();
        // Four separate support/recovery trajectories, all with fixed leg widths.
        int[,] farFore={{43,55},{37,56},{34,53},{43,57}};
        int[,] farHind={{20,57},{28,55},{20,56},{24,54}};
        int[,] nearFore={{46,57},{39,57},{36,55},{41,55}};
        int[,] nearHind={{23,55},{29,57},{23,57},{23,57}};
        int fx=farFore[phase,0],fy=farFore[phase,1],hx=farHind[phase,0],hy=farHind[phase,1];
        g.Limb(36,48+dy,37,52+dy,fx,fy,2,'E');g.Rect(fx-1,fy,4,1,'E');
        g.Limb(25,49+dy,23,52+dy,hx,hy,2,'E');g.Rect(hx-1,hy,4,1,'E');
        SideTail(g,6,42+dy);
        g.Rows(19,41+dy,SideBody,'E');g.Shade(22,42+dy,16,6,'e');
        g.Shade(23,43+dy,15,6,'o');g.Shade(28,48+dy,10,3,'V');
        g.Stamp(25,48+dy,"EE.E...",".EEE...","..EE.E.","..E.EE.");
        g.Stamp(24,42+dy,".RRR","RRR.",".RR.");
        fx=nearFore[phase,0];fy=nearFore[phase,1];hx=nearHind[phase,0];hy=nearHind[phase,1];
        g.Limb(38,49+dy,39,52+dy,fx,fy-1,3,'o');g.Rect(fx-1,fy,4,1,'o');
        g.Limb(27,49+dy,26,53+dy,hx,hy-1,3,'o');g.Rect(hx-1,hy,4,1,'o');
        g.Shade(25,49+dy,3,3,'e');g.Shade(37,49+dy,3,2,'e');
        SideEar(g,37,29+dy,false);SideEar(g,46,29+dy,true);
        SideFace(g,35,35+dy,dark);
        return g.Outline();
    }
    static void FrontEars(Grid g,int x,int y,bool back){
        g.Stamp(x,y,".VVo...","VVVoo..","VRRooo.",".RRooo.","..Eooo.","..EEoo.","...Eoo.");
        g.Stamp(x+14,y,"...oVV.","..ooVVV",".ooooVV",".ooRee.",".ooRe..","..ooE..","..oo...");
        if(back){g.Shade(x+1,y+1,3,3,'E');g.Shade(x+16,y+1,3,3,'e');}
    }
    static void FrontTail(Grid g,int x,int y,bool rear){
        if(!rear){
            g.Stamp(x,y,"...eeee...",".eeeVVee..","eRReeVeee.","eRReeVVeeE",".EeeeVeeEE","..EEeVeeEE","...EEEEEEE","......EEEE");
            g.Line(x+8,y+6,x+13,y+10,2,'E');
        }else{
            g.Line(x-2,y+3,x+2,y+6,2,'E');
            g.Stamp(x,y,"...eeeee....","..eeeVeee...",".eeeeVVeee..",".eeVVVVVeEE.",".EeeVeRRReEE","..EeVeeeReEE","...EEVeeeeEE","....EEEEEEE.","......EEE...");
        }
    }
    static Grid Front(int phase){
        int[] bob={0,1,0,1};int dy=bob[phase];var g=new Grid();
        // The rear pair stays visible outside the broad, low head.
        int[,] leftRear={{18,51},{20,49},{21,52},{18,50}};
        int[,] rightRear={{46,49},{44,52},{45,50},{46,52}};
        int lx=leftRear[phase,0],ly=leftRear[phase,1],rx=rightRear[phase,0],ry=rightRear[phase,1];
        g.Limb(26,42+dy,22,46+dy,lx,ly-1,2,'E');g.Rect(lx-1,ly,4,1,'E');
        g.Limb(38,42+dy,43,46+dy,rx,ry-1,2,'E');g.Rect(rx-1,ry,4,1,'E');
        FrontTail(g,12,32+dy,false);
        g.Rows(23,36+dy,new int[]{5,13,2,15,1,17,0,18,0,18,0,18,0,18,1,17,2,16,4,14,6,12},'E');
        g.Shade(26,37+dy,12,7,'e');g.Stamp(28,37+dy,".RRR.","RRR..",".RR..");
        int[,] leftFore={{23,57},{26,55},{24,57},{21,55}};
        int[,] rightFore={{41,55},{39,57},{42,55},{41,57}};
        lx=leftFore[phase,0];ly=leftFore[phase,1];rx=rightFore[phase,0];ry=rightFore[phase,1];
        g.Limb(26,48+dy,24,52+dy,lx,ly-1,3,'o');g.Rect(lx-1,ly,4,1,'o');
        g.Limb(39,48+dy,41,52+dy,rx,ry-1,3,'o');g.Rect(rx-1,ry,4,1,'o');
        g.Rect(29,50+dy,8,3,'V');g.Stamp(31,50+dy,"E.E",".E.","E.E");
        FrontEars(g,22,30+dy,false);
        int x=22,y=37+dy;
        g.Rows(x,y,FrontHead,'o');g.Shade(x,y+9,4,5,'E');g.Shade(x+17,y+8,4,6,'e');g.Shade(x+4,y+13,14,2,'e');
        g.Stamp(x+3,y+4,".EEEE..","EEEEEE.","EEFFFE.","EEFFFE.",".EfFE..","..EE...");
        g.Stamp(x+12,y+3,".EEEE.","EKKKKE","EKKrKE","EKKrKE",".EKKE.","..EE..");
        g.Stamp(x+8,y+11,"..KKKK","KKKFK.",".F....");
        g.Stamp(x+1,y+8,"RR.",".RR","..R");g.Stamp(x+17,y+10,"RR","R.");
        return g.Outline();
    }
    static Grid Back(int phase){
        int[] bob={0,1,0,1};int dy=bob[phase];var g=new Grid();
        int[,] leftFore={{20,48},{22,46},{21,49},{19,46}};
        int[,] rightFore={{44,46},{42,49},{44,46},{45,49}};
        int lx=leftFore[phase,0],ly=leftFore[phase,1],rx=rightFore[phase,0],ry=rightFore[phase,1];
        g.Limb(27,39+dy,23,43+dy,lx,ly-1,2,'E');g.Rect(lx-1,ly,4,1,'E');
        g.Limb(37,39+dy,41,43+dy,rx,ry-1,2,'E');g.Rect(rx-1,ry,4,1,'E');
        FrontEars(g,22,29+dy,true);
        g.Rows(23,35+dy,new int[]{6,12,3,15,1,17,0,18,0,18,0,18,0,18,1,17,3,15,6,12},'E');
        g.Shade(27,36+dy,10,7,'o');g.Shade(29,36+dy,4,2,'e');
        int[,] leftHind={{24,57},{26,55},{23,57},{22,55}};
        int[,] rightHind={{40,55},{38,57},{41,55},{40,57}};
        lx=leftHind[phase,0];ly=leftHind[phase,1];rx=rightHind[phase,0];ry=rightHind[phase,1];
        g.Limb(27,49+dy,25,53+dy,lx,ly-1,3,'o');g.Rect(lx-1,ly,4,1,'o');
        g.Limb(38,49+dy,40,53+dy,rx,ry-1,3,'o');g.Rect(rx-1,ry,4,1,'o');
        g.Rows(22,41+dy,new int[]{6,14,3,17,1,19,0,20,0,20,0,20,0,20,0,20,1,19,2,18,4,16,6,14},'E');
        g.Rows(24,42+dy,new int[]{5,11,2,14,1,15,0,16,0,16,0,16,1,15,2,14,4,12},'o');
        g.Shade(28,43+dy,8,3,'e');g.Stamp(29,46+dy,".RRR","RRR.",".RR.");
        FrontTail(g,41,43+dy,true);
        return g.Outline();
    }
    public static void Build(string root){
        string[] directions={"front","left","right","up"};
        for(int d=0;d<4;d++)for(int f=0;f<4;f++){
            Grid g=d==0?Front(f):d==1?Side(f,true).Mirror():d==2?Side(f,false):Back(f);
            g.Save(Path.Combine(root,"run-"+directions[d]+"-"+f+".grid.txt"));
            if(f==1)g.Save(Path.Combine(root,"idle-"+directions[d]+".grid.txt"));
        }
        Console.WriteLine("Authored 16 native frames from fixed-size head/body/ear/tail parts.");
    }
}
'@
[SangchiNativePartsV3]::Build($PSScriptRoot)
