param()
$ErrorActionPreference = 'Stop'
# Rebuild editable native grids from fixed-size parts. The exporter only reads grids.
Add-Type -TypeDefinition @'
using System;
using System.IO;
public static class SangchiNativePartsV5 {
    sealed class Grid {
        public char[,] P = new char[64,64];
        public Grid(){for(int y=0;y<64;y++)for(int x=0;x<64;x++)P[x,y]='.';}
        public void Dot(int x,int y,char c){if(x<2||x>61||y<2||y>61)throw new Exception("Part outside safe canvas");P[x,y]=c;}
        public void Rect(int x,int y,int w,int h,char c){for(int j=0;j<h;j++)for(int i=0;i<w;i++)Dot(x+i,y+j,c);}
        public void Shade(int x,int y,int w,int h,char c){for(int j=0;j<h;j++)for(int i=0;i<w;i++)if(P[x+i,y+j]!='.')Dot(x+i,y+j,c);}
        public void Stamp(int x,int y,params string[] rows){for(int j=0;j<rows.Length;j++)for(int i=0;i<rows[j].Length;i++)if(rows[j][i]!='.')Dot(x+i,y+j,rows[j][i]);}
        // Surface-only paint: never adds opaque cells or changes the accepted anatomy.
        public void Mask(int x,int y,params string[] rows){for(int j=0;j<rows.Length;j++)for(int i=0;i<rows[j].Length;i++)if(rows[j][i]!='.'&&P[x+i,y+j]!='.')Dot(x+i,y+j,rows[j][i]);}
        public void Rows(int x,int y,int[] edges,char c){for(int j=0;j<edges.Length/2;j++)for(int i=edges[j*2];i<=edges[j*2+1];i++)Dot(x+i,y+j,c);}
        public void Limb(int ax,int ay,int bx,int by,int cx,int cy,int width,char c){
            var part=new Grid();part.Line(ax,ay,bx,by,width,c);part.Line(bx,by,cx,cy,width,c);
            for(int y=2;y<62;y++)for(int x=2;x<62;x++)if(part.P[x,y]!='.'){
                char tone=c;
                if(width==3&&(part.P[x-1,y]=='.'||part.P[x,y-1]=='.'))tone='e';
                if(y>ay+2&&(part.P[x+1,y]=='.'||part.P[x,y+1]=='.'))tone=width==3?'E':'c';
                if(y>ay+4&&part.P[x+1,y]=='.'&&part.P[x,y+1]=='.')tone='c';
                Dot(x,y,tone);
            }
        }
        public void Paw(int x,int y,bool near){Rect(x,y,4,1,near?'E':'c');if(near){Dot(x+1,y,'o');Dot(x+2,y,'E');}else Dot(x+1,y,'E');}
        public Grid ContourDepth(){
            var q=new Grid();for(int y=2;y<62;y++)for(int x=2;x<62;x++){
                char c=P[x,y];if(c=='.')continue;
                // A second ink cell only along broad unlit undersides; upper edges stay thin.
                if(c=='c'&&P[x,y+1]=='.'&&P[x-1,y]!='.'&&P[x+1,y]!='.')c='K';
                q.P[x,y]=c;
            }return q;
        }
        public void Line(int ax,int ay,int bx,int by,int w,char c){int n=Math.Max(Math.Abs(bx-ax),Math.Abs(by-ay));for(int i=0;i<=n;i++){int x=n==0?ax:ax+(int)Math.Round((bx-ax)*(double)i/n);int y=n==0?ay:ay+(int)Math.Round((by-ay)*(double)i/n);Rect(x-w/2,y-w/2,w,w,c);}}
        public Grid Mirror(){var q=new Grid();for(int y=0;y<64;y++)for(int x=0;x<64;x++)q.P[64-x<64?64-x:0,y]=P[x,y];return q;}
        public Grid Outline(){var q=new Grid();for(int y=2;y<62;y++)for(int x=2;x<62;x++)if(P[x,y]!='.'){q.P[x,y]=P[x,y];if(P[x-1,y]=='.')q.P[x-1,y]='K';if(P[x+1,y]=='.')q.P[x+1,y]='K';if(P[x,y-1]=='.')q.P[x,y-1]='K';if(P[x,y+1]=='.')q.P[x,y+1]='K';}return q;}
        public void Save(string path){var rows=new string[64];for(int y=0;y<64;y++){var row=new char[64];for(int x=0;x<64;x++)row[x]=P[x,y];rows[y]=new string(row);}File.WriteAllLines(path,rows);}
    }
    // Fixed native silhouettes; the crouched limbs articulate beneath the low chest.
    static readonly int[] Hump={7,13,4,16,2,18,1,19,0,20,0,21,0,21,0,21,0,21,1,20,1,20,2,19,4,17,7,14};
    static readonly int[] Head={3,8,1,10,0,11,0,12,0,13,0,14,1,14,2,13,3,11,5,9};
    static readonly int[] FrontHead={5,11,2,14,1,15,0,16,0,16,1,15,2,14,3,13,5,11,7,9};
    static readonly int[] Bob={0,1,0,0};
    static void Leg(Grid g,int ax,int ay,int bx,int by,int cx,int cy,bool near){
        var p=new Grid();int w=near?2:1;p.Line(ax,ay,bx,by,w,'o');p.Line(bx,by,cx,cy,w,'o');
        for(int y=2;y<62;y++)for(int x=2;x<62;x++)if(p.P[x,y]!='.'){
            char c=near?'o':'E';
            if(near&&(p.P[x-1,y]=='.'||p.P[x,y-1]=='.'))c='e';
            if(p.P[x,y+1]=='.'&&y>ay+1)c=near?'E':'c';
            g.Dot(x,y,c);
        }
    }
    static void Toes(Grid g,int x,int y,bool near){
        g.Rect(x-1,y,3,1,near?'b':'c');g.Dot(x,y,near?'f':'b');
        if(near)g.Dot(x+1,y,'F');
    }
    static void Leaf(Grid g,int x,int y){
        g.Stamp(x,y,"..eeee...",".eeVVee..","eeEVVeee.",".eVEVeEE.", "..EEVEc..","....cc...");
        g.Mask(x,y,"..eVee...",".eVeoEE..","eEVEVoEE.",".cVEVEcc.","..EcVcc..","....cc...");
        g.Mask(x,y+2,".RR.","..R.");
    }
    static void Ear(Grid g,int x,int y,bool far){
        g.Stamp(x,y,".eee.","eVVee","eVREc",".EeEc","..cc.");
        if(far)g.Mask(x,y,".eEE.","eVeEE","EeREc",".EEcc","..cc.");
    }
    static void Torso(Grid g,int x,int y){
        g.Rows(x,y,Hump,'E');
        g.Mask(x,y,
            ".......eeeVVee.......","....eeeeeVeeeeEEE....","..eeeeVVeeooooooEEE..",
            ".eeeeVVeeooooooooEEE.","eeeeeooooooooooooEEE.","eeeoooooooooooooEEEE.",
            "EEoooooooooooooEEEcc.","EEooooooooooooEEEccc.","EEoooooooooooEEEcccc.",
            ".EEoooooooooEEEccc...",".EEooooooEEEEcccc....","..EEoooEEEEccccc.....",
            "....EEEccccccc.......",".......cccKKcc.......");
        g.Mask(x+6,y+3,".cRr","RRRc",".RE.","..c.");
        g.Mask(x+13,y+5,".cR.","RrRc",".Rc.","..c.");
    }
    static void Haunch(Grid g,int x,int y){
        g.Rows(x,y,new int[]{2,5,1,6,0,7,0,7,1,6,2,5},'o');
        g.Mask(x,y,"..eeee..",".eVoEEE.","eVooEEEc","eoooEEcc",".EEEccc.","..cKKc..");
    }
    static void Face(Grid g,int x,int y,bool dark){
        g.Rows(x,y,Head,'o');
        g.Mask(x,y,"...eeeVee.......",".eeeVVooooE.....","eeeeooooooEE....",
            "eeooooooooEEE...","EooooooooooEEE..","EEooooooooooEEE.",
            ".EEooooooooEEEc.","..EEoooooEEEcc..","...EEooEEEcc....",".....cKKccc.....");
        g.Mask(x+6,y+2,".mE.","cFFc","cFfc",".cc.");
        if(dark)g.Mask(x+6,y+2,".mE.","cKrK","cKKc",".cc.");
        g.Mask(x+2,y+5,"cR.",".rR","..c");
        g.Mask(x+9,y+7,"KKFK","cEcc");
        g.Mask(x+14,y+5,"r");
    }
    static Grid Side(int f,bool dark){
        int dy=Bob[f];var g=new Grid();
        int[,] ff={{46,55},{44,56},{44,57},{49,57}};
        int[,] fh={{23,55},{29,55},{19,56},{19,57}};
        int[,] nf={{50,57},{41,57},{39,55},{45,55}};
        int[,] nh={{19,57},{33,57},{22,57},{27,55}};
        int[,] fek={{42,53},{40,54},{41,54},{44,54}};
        int[,] hek={{25,53},{28,53},{23,53},{23,54}};
        Leg(g,39,50+dy,fek[f,0],fek[f,1],ff[f,0],ff[f,1]-1,false);Toes(g,ff[f,0],ff[f,1],false);
        Leg(g,25,49+dy,hek[f,0],hek[f,1],fh[f,0],fh[f,1]-1,false);Toes(g,fh[f,0],fh[f,1],false);
        int[] tailDy={0,1,0,-1};int ty=tailDy[f];
        g.Line(13,53+ty,17,53+ty,2,'E');g.Line(17,53+ty,21,50+dy,2,'E');Leaf(g,6,50+ty);
        Torso(g,19,40+dy);
        g.Rows(35,46+dy,new int[]{0,2,0,4,0,6,0,7,0,8,0,8,0,7,0,6,1,4},'o');
        g.Mask(35,46+dy,"eeE......","eeeEE....","ooooEEE..","oooooEEE.","oooooEEcc","ooooEEccc","ooEEEccc.","EEEcccc..",".cccc....");
        g.Mask(32,51+dy,"bVVbbE","bVEbcc","EEccc.");
        int[] hip={-1,1,-1,0};
        Leg(g,27+hip[f],50+dy,25+hip[f],54+dy,nh[f,0],nh[f,1]-1,true);Toes(g,nh[f,0],nh[f,1],true);
        Haunch(g,23+hip[f],48+dy);
        int[,] elbow={{44,54},{40,55},{38,53},{43,53}};
        Leg(g,41,51+dy,elbow[f,0],elbow[f,1],nf[f,0],nf[f,1]-1,true);Toes(g,nf[f,0],nf[f,1],true);
        Ear(g,44,41+dy,true);Ear(g,39,43+dy,false);
        Face(g,40,46+dy,dark);
        return g.ContourDepth().Outline();
    }
    static void FrontFace(Grid g,int x,int y){
        g.Rows(x,y,FrontHead,'o');
        g.Mask(x,y,".....eeVee.......","..eeeeVeeoooEEE..",".eeeeoooooooEEEE.",
            "eeoooooooooooEEEc","EEooooooooooEEEcc",".EEooooooooEEEcc.",
            "..EEooooooEEEcc..","...EEooooEEEcc...",".....EEEEEcc.....",".......ccc.......");
        g.Mask(x+3,y+3,".mE.","cFFc","cFfc",".cc.");
        g.Mask(x+11,y+3,".mE.","cKrK","cKKc",".cc.");
        g.Mask(x+1,y+5,"cR.",".rR","..c");
        g.Mask(x+7,y+8,"KrK",".F.");
        g.Mask(x+3,y+7,"EE..","..E.");
        g.Mask(x+11,y+7,"..EE",".E..");
    }
    static void FrontEar(Grid g,int x,int y,bool right){
        // A dark rim separates the leaf ear from the rump behind it; the base stays open.
        string[] rows={"..KKK..",".KeeEK.","KeVVeeK","KeVEeeK","KEReEcK",".KEoEK.","..EoE.."};
        if(right)for(int i=0;i<rows.Length;i++){char[] r=rows[i].ToCharArray();Array.Reverse(r);rows[i]=new string(r);}
        g.Line(x+3,y+6,x+(right?1:5),y+9,2,'E');
        g.Stamp(x,y,rows);
    }
    static Grid Front(int f){
        // Forward scurry: narrow paw lanes and diagonal support, without a hop.
        var g=new Grid();int dy=0;
        int[,] lh={{24,52},{24,54},{25,54},{25,53}};
        int[,] rh={{40,54},{40,53},{39,52},{39,54}};
        Leg(g,27,47,26,50,lh[f,0],lh[f,1]-1,false);Toes(g,lh[f,0],lh[f,1],false);
        Leg(g,37,47,38,50,rh[f,0],rh[f,1]-1,false);Toes(g,rh[f,0],rh[f,1],false);
        g.Line(17,46+dy,21,44+dy,2,'E');g.Line(21,44+dy,25,47+dy,2,'E');Leaf(g,10,43+dy);
        g.Rows(22,39+dy,new int[]{7,13,4,16,2,18,1,19,0,20,0,20,0,20,0,20,0,20,1,19,2,18,4,16,6,14,8,12},'E');
        g.Mask(22,39+dy,".......eeVee.........","....eeVVeeoooEEE.....","..eeeeeeoooooooEEE...",
            ".eeeeeooooooooooEEE..","eeeeeoooooooooooEEE..","EEoooooooooooooEEEcc.","EEooooooooooooEEEccc.",
            "EEoooooooooooEEEcccc.","EEooooooooooEEEccccc.",".EEooooooooEEEcccc...","..EEEoooEEEccccc.....");
        g.Mask(29,42+dy,".cRr","RRRc",".RE.","..c.");
        int[,] lf={{28,57},{28,56},{29,55},{29,57}};
        int[,] rf={{36,55},{36,57},{35,57},{35,56}};
        Leg(g,29,52,28,54,lf[f,0],lf[f,1]-1,true);Toes(g,lf[f,0],lf[f,1],true);
        Leg(g,35,52,36,54,rf[f,0],rf[f,1]-1,true);Toes(g,rf[f,0],rf[f,1],true);
        FrontEar(g,22,40,false);FrontEar(g,36,40,true);
        FrontFace(g,24,46+dy);
        return g.ContourDepth().Outline();
    }
    static Grid Back(int f){
        var g=new Grid();int dy=Bob[f];
        int[,] lf={{21,51},{23,49},{21,52},{20,50}};
        int[,] rf={{43,49},{41,52},{44,50},{43,52}};
        Leg(g,28,45+dy,24,48,lf[f,0],lf[f,1]-1,false);Toes(g,lf[f,0],lf[f,1],false);
        Leg(g,36,45+dy,40,48,rf[f,0],rf[f,1]-1,false);Toes(g,rf[f,0],rf[f,1],false);
        Ear(g,25,37+dy,true);Ear(g,34,36+dy,false);
        g.Rows(26,40+dy,new int[]{3,8,1,10,0,11,0,11,0,11,1,10,2,9,3,8},'E');
        g.Mask(26,40+dy,"...eeVee....",".eeeeeoooEE.","eeeeooooEEEE","EooooooEEccc","EEoooEEEcccc",".EEEEEccc...","..cKKccc....");
        int[,] lh={{24,57},{27,55},{23,57},{22,55}};
        int[,] rh={{40,55},{38,57},{41,55},{40,57}};
        Leg(g,27,51+dy,25,54,lh[f,0],lh[f,1]-1,true);Toes(g,lh[f,0],lh[f,1],true);
        Leg(g,38,51+dy,40,54,rh[f,0],rh[f,1]-1,true);Toes(g,rh[f,0],rh[f,1],true);
        g.Rows(22,42+dy,new int[]{7,14,4,17,2,19,1,20,0,21,0,21,0,21,0,21,1,20,1,20,2,19,4,17,6,15,8,13},'E');
        g.Mask(22,42+dy,".......eeVVeeE........","....eeVVeeeeoooEEE....","..eeeeVVeeoooooooEEE..",
            ".eeeeeooooooooooooEEE.","eeeeeoooooooooooooEEE.","EEoooooooooooooooEEcc.","EEooooooooooooooEEccc.",
            "EEoooooooooooooEEcccc.",".EEoooooooooooEEcccc..",".EEoooooooooEEEcccc...","..EEEooooEEEEcccc.....",
            "....EEEEEcccccc.......","......ccKKcccc........");
        g.Mask(30,46+dy,".cRr","RRRc",".RE.","..c.");
        g.Line(41,52+dy,45,55,2,'E');g.Line(45,55,50,54,2,'E');Leaf(g,48,51);
        return g.ContourDepth().Outline();
    }
    public static void Build(string root){
        string[] dirs={"front","left","right","up"};
        for(int d=0;d<4;d++)for(int f=0;f<4;f++){
            Grid g=d==0?Front(f):d==1?Side(f,true).Mirror():d==2?Side(f,false):Back(f);
            g.Save(Path.Combine(root,"run-"+dirs[d]+"-"+f+".grid.txt"));
            if(f==1)g.Save(Path.Combine(root,"idle-"+dirs[d]+".grid.txt"));
        }
        Console.WriteLine("Authored 16 low rodent-scurry frames: hunched rump, lowered tapered head, folded limbs, low leaf-tail.");
    }
}
'@
[SangchiNativePartsV5]::Build($PSScriptRoot)
