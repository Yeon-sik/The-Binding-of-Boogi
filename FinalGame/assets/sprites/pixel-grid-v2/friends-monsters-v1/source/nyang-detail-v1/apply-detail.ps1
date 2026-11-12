param()
$ErrorActionPreference='Stop'
# Native surface pass; attack poses are rebuilt with a fixed lower body afterward.
Add-Type -TypeDefinition @'
using System;
using System.IO;
public static class DetailHansungNyangV1 {
    static readonly string[] Dirs={"front","left","right","up"};
    static readonly string[] SideShoulders={
        "KKdgggggrRgggKK",
        "KlggggrRgggdKK"
    };
    static char[,] Read(string path){var rows=File.ReadAllLines(path);if(rows.Length!=64)throw new Exception("Expected 64 rows");var a=new char[64,64];for(int y=0;y<64;y++){if(rows[y].Length!=64)throw new Exception("Expected 64 columns");for(int x=0;x<64;x++)a[x,y]=rows[y][x];}return a;}
    static void Save(char[,] a,string path){var rows=new string[64];for(int y=0;y<64;y++){var r=new char[64];for(int x=0;x<64;x++)r[x]=a[x,y];rows[y]=new string(r);}File.WriteAllLines(path,rows);}
    static bool Fur(char c){return "gmBHSodlt".IndexOf(c)>=0;}
    static bool Red(char c){return c=='r'||c=='R';}
    static bool Inside(int x,int y,int x0,int y0,int x1,int y1){return x>=x0&&x<=x1&&y>=y0&&y<=y1;}
    static bool Protected(int d,int x,int y){
        if(d==0)return Inside(x,y,21,22,30,30)||Inside(x,y,36,22,43,30);
        if(d==1)return Inside(x,y,20,24,29,32);
        if(d==2)return Inside(x,y,36,24,46,33);
        return false;
    }
    static char NearbySkin(char[,] a,int x,int y){
        for(int r=1;r<=4;r++)for(int j=-r;j<=r;j++)for(int i=-r;i<=r;i++){
            int px=x+i,py=y+j;if(px<1||px>62||py<1||py>62)continue;
            if("gdl".IndexOf(a[px,py])>=0)return a[px,py];
        }
        return 'g';
    }
    static void FurVolume(char[,] a,int d,int x0,int y0,int x1,int y1,bool head){
        var before=(char[,])a.Clone();var bottoms=new int[64];
        for(int x=x0;x<=x1;x++){bottoms[x]=y0;for(int y=y0;y<=y1;y++)if(before[x,y]!='.')bottoms[x]=y;}
        for(int y=y0;y<=y1;y++){
            int left=x1,right=x0;for(int x=x0;x<=x1;x++)if(before[x,y]!='.'){left=Math.Min(left,x);right=Math.Max(right,x);}
            for(int x=left;x<=right;x++){
                if(!Fur(before[x,y])||(head&&Protected(d,x,y)))continue;
                int edge=x-left,far=right-x,depth=bottoms[x]-y,t=y-y0;char c='g';
                // Closely spaced values follow the actual contour; no geometric navy wedge.
                if((edge<(head?3:2)&&t<(y1-y0)*.70)||(t<2&&x<(left+right)/2+1))c='l';
                if(far<(head?3:2)||depth<3)c='d';
                if(head&&depth<2&&x>(left+right)/2)c='m';
                a[x,y]=c;
            }
        }
    }
    static void FurPatch(char[,] a,int d,int x,int y,params string[] rows){
        for(int j=0;j<rows.Length;j++)for(int i=0;i<rows[j].Length;i++)if(rows[j][i]!='.'&&Fur(a[x+i,y+j])&&!Protected(d,x+i,y+j))a[x+i,y+j]=rows[j][i];
    }
    static void EarShade(char[,] a,char[,] source,int x0,int y0,int x1,int y1,bool grayFold){
        var before=(char[,])a.Clone();
        for(int y=y0;y<=y1;y++)for(int x=x0;x<=x1;x++){
            char c=before[x,y];if(Red(c)){
                bool right=!Red(before[x+1,y]),bottom=!Red(before[x,y+1]);
                a[x,y]=right||bottom?'R':'r';
                if(right&&bottom)a[x,y]='c';
            }else if(grayFold&&source[x,y]=='m'&&Fur(c)){
                a[x,y]=before[x-1,y]=='K'?'l':before[x+1,y]=='K'?'m':'d';
            }
        }
    }
    static void BagShade(char[,] a,int x0,int y0,int x1,int y1){
        var before=(char[,])a.Clone();
        for(int y=y0;y<=y1;y++)for(int x=x0;x<=x1;x++)if(Red(before[x,y])){
            bool right=!Red(before[x+1,y]),bottom=!Red(before[x,y+1]);
            a[x,y]=right||bottom?'R':'r';if(right&&bottom)a[x,y]='c';
        }
    }
    static void WornRed(char[,] a,int x,int y,int w){for(int i=0;i<w;i++)if(Red(a[x+i,y]))a[x+i,y]='r';}
    static void Forehead(char[,] a,int d){
        if(d==3)return;
        int x0=d==0?27:d==1?24:38,y0=d==0?15:20,w=d==0?11:6,h=d==0?5:4;
        var skin=(char[,])a.Clone();
        for(int y=y0;y<y0+h;y++)for(int x=x0;x<x0+w;x++)if(a[x,y]=='K'&&a[x-1,y]!='.'&&a[x+1,y]!='.'&&a[x,y-1]!='.'&&a[x,y+1]!='.')a[x,y]=NearbySkin(skin,x,y);
        if(d==0){FurPatch(a,d,27,15,"..dd.",".m...",".m...","..mm.","...d.");FurPatch(a,d,33,15,"..dd.",".m...",".m...","..mm.","...d.");}
        else if(d==1){FurPatch(a,d,24,20,".dd","m..",".d.");FurPatch(a,d,27,20,".d.","m..",".d.");}
        else {FurPatch(a,d,38,20,"dd.","..m",".d.");FurPatch(a,d,41,20,".d.","..m",".d.");}
    }
    static void Feet(char[,] a,int startY){
        var before=(char[,])a.Clone();
        for(int y=startY;y<=58;y++)for(int x=4;x<60;x++)if(Fur(before[x,y])){
            char c='g';if(before[x-1,y]=='K'||before[x,y-1]=='K')c='l';
            if(before[x+1,y]=='K'||before[x,y+1]=='K')c='d';a[x,y]=c;
        }
    }
    static char[,] BodyBlank(){var a=new char[64,64];for(int y=0;y<64;y++)for(int x=0;x<64;x++)a[x,y]='.';return a;}
    static void BodyStamp(char[,] a,int x,int y,params string[] rows){for(int j=0;j<rows.Length;j++)for(int i=0;i<rows[j].Length;i++)if(rows[j][i]!='.')a[x+i,y+j]=rows[j][i];}
    static void BodyOver(char[,] a,char[,] b){for(int y=0;y<64;y++)for(int x=0;x<64;x++)if(b[x,y]!='.')a[x,y]=b[x,y];}
    static void BodyContour(char[,] a){var old=(char[,])a.Clone();for(int y=1;y<63;y++)for(int x=1;x<63;x++)if(old[x,y]!='.'&&(old[x-1,y]=='.'||old[x+1,y]=='.'||old[x,y-1]=='.'||old[x,y+1]=='.'))a[x,y]='K';}
    static void BodyForm(char[,] a,int y0,params int[] spans){
        int rows=spans.Length/2;
        for(int j=0;j<rows;j++)for(int x=spans[j*2];x<=spans[j*2+1];x++){
            int left=x-spans[j*2],right=spans[j*2+1]-x;char c='g';
            if(left<2&&j<rows-2)c='l';if(right<2||j>=rows-2)c='d';a[x,y0+j]=c;
        }
    }
    static void ReshapeBody(char[,] a,int d){
        var old=(char[,])a.Clone();var b=BodyBlank();int top=d==0?40:43;
        if(d==0){
            BodyForm(b,40,27,37,26,38,25,39,25,39,25,40,24,40,24,40,24,40,24,40,24,40,24,40,25,40,25,40,24,40);
            var arm=BodyBlank();BodyForm(arm,41,24,26,23,26,22,25,21,25,20,24,20,24,19,23,19,22,19,22,19,22,20,22,20,22);BodyContour(arm);
            // Open the shoulder into the chest, keep a clear inner forearm contour and hand.
            arm[25,42]='g';arm[26,42]='g';arm[20,49]='l';arm[21,49]='g';arm[20,50]='l';arm[21,50]='g';arm[21,51]='g';BodyOver(b,arm);
            var opposite=BodyBlank();for(int y=0;y<64;y++)for(int x=1;x<64;x++)opposite[64-x,y]=arm[x,y];BodyOver(b,opposite);
            BodyStamp(b,25,40,"KrK","KrK","Krr",".rR",".rR",".rR",".RK","..K");
            BodyStamp(b,37,40,"KrK","KrK","rrK","Rr.","Rr.","Rr.","KR.","K..");
            for(int y=43;y<=51;y++)for(int x=27;x<=38;x++)if((old[x,y]=='c'||old[x,y]=='b')&&b[x,y]!='.')b[x,y]=old[x,y];
        }else{
            // Same 17px torso depth and rounded arm in both profiles; head features stay independent.
            BodyForm(b,43,29,40,28,41,27,41,26,42,26,42,26,42,26,42,26,41,27,41,28,40,29,39);
            var arm=BodyBlank();BodyForm(arm,44,31,33,30,34,30,34,30,34,29,33,29,33,29,33,30,33,31,32);BodyContour(arm);
            for(int x=31;x<=33;x++)arm[x,44]=x==31?'l':'g';BodyOver(b,arm);
            BodyStamp(b,38,43,".KKKK..","KrrrRK.","KrrrRRK","KrrrRRK","KrrrrRK","KRRRrRK","KrrrRRK","KrrRRRK",".KRRRK.","..KKK..");
            BodyStamp(b,39,47,"cccc","rRRR");
            BodyStamp(b,34,43,"rR...","rRK..",".rRK.",".rRK.",".rRK.",".rRK.","..RK.","..rK.","...K.");
            if(d==2){var mirrored=BodyBlank();for(int y=0;y<64;y++)for(int x=1;x<64;x++)mirrored[64-x,y]=b[x,y];b=mirrored;}
        }
        for(int y=top;y<=53;y++)for(int x=4;x<60;x++)a[x,y]='.';
        // Keep the original tail and feet registration while the new torso covers its attachment.
        int tailLeft=d==0?40:d==1?38:17,tailRight=d==0?51:d==1?51:26;
        for(int y=d==0?50:49;y<=53;y++)for(int x=tailLeft;x<=tailRight;x++)a[x,y]=old[x,y];
        BodyOver(a,b);
        int joinY=top-1,joinLeft=d==0?27:d==1?31:26,joinRight=d==0?37:d==1?38:33;
        for(int x=joinLeft;x<=joinRight;x++)if(a[x,joinY]=='K'&&a[x,joinY-1]!='.'&&a[x,joinY+1]!='.')a[x,joinY]='d';
        BodyContour(a);
    }
    static char[,] Master(char[,] source,int d){
        var a=(char[,])source.Clone();
        for(int y=0;y<64;y++)for(int x=0;x<64;x++)if(a[x,y]=='o')a[x,y]='g';
        if(d==0){
            FurVolume(a,d,13,13,47,38,true);FurVolume(a,d,17,40,46,58,false);
            EarShade(a,source,15,8,26,19,false);EarShade(a,source,38,11,46,20,true);
            BagShade(a,21,39,40,48);BagShade(a,40,51,46,55);
            WornRed(a,23,41,2);WornRed(a,39,42,1);
            FurPatch(a,d,20,17,".tt..","tttt.",".ttt.","..t..");
            FurPatch(a,d,17,31,".tt.","tttt",".tt.","..t.");
            FurPatch(a,d,39,18,"tt..",".tt.","..t.");
            FurPatch(a,d,25,42,".tt.","ttt.",".t..");FurPatch(a,d,19,47,"tt",".t");
        }else if(d==1){
            FurVolume(a,d,18,19,50,42,true);FurVolume(a,d,27,43,45,58,false);
            EarShade(a,source,24,12,31,18,true);EarShade(a,source,33,8,46,22,false);
            BagShade(a,30,43,41,53);WornRed(a,32,45,1);WornRed(a,37,44,2);
            FurPatch(a,d,31,22,".tt.","tttt",".tt.");FurPatch(a,d,39,34,".tt.","ttt.",".t..");FurPatch(a,d,29,46,".t.","ttt",".t.");
        }else if(d==2){
            FurVolume(a,d,16,19,50,42,true);FurVolume(a,d,19,43,41,58,false);
            EarShade(a,source,22,8,35,21,false);EarShade(a,source,36,12,43,19,true);
            BagShade(a,23,43,38,53);WornRed(a,26,44,2);WornRed(a,33,46,1);
            FurPatch(a,d,29,22,".tt.","tttt",".tt.");FurPatch(a,d,21,33,".tt.",".ttt","..t.");FurPatch(a,d,34,47,".t.","ttt",".t.");
        }else{
            FurVolume(a,d,16,17,50,42,true);FurVolume(a,d,19,43,45,58,false);
            EarShade(a,source,17,11,29,21,true);EarShade(a,source,39,8,48,21,false);
            BagShade(a,25,43,42,53);WornRed(a,29,45,3);WornRed(a,27,44,2);
            FurPatch(a,d,24,23,".tt.","ttt.",".t..");FurPatch(a,d,23,48,"tt.",".tt");
        }
        Forehead(a,d);Feet(a,54);if(d<3)ReshapeBody(a,d);return a;
    }
    static void StampWalk(char[,] target,char[,] detail,int dx,int dy,int d){
        for(int y=0;y<=53;y++)for(int x=0;x<64;x++)if(detail[x,y]!='.'&&target[x+dx,y+dy]!='.')target[x+dx,y+dy]=detail[x,y];
        if(d<3){
            int top=d==0?39:42;
            for(int y=top+dy;y<=53+dy;y++)for(int x=1;x<63;x++)target[x,y]='.';
            for(int y=top;y<=53;y++)for(int x=1;x<63;x++)if(detail[x,y]!='.')target[x+dx,y+dy]=detail[x,y];
            BodyContour(target);
        }
        var before=(char[,])target.Clone();
        for(int y=51;y<63;y++)for(int x=1;x<63;x++)if(before[x,y]!='.'&&(before[x-1,y]=='.'||before[x+1,y]=='.'||before[x,y-1]=='.'||before[x,y+1]=='.'))target[x,y]='K';
    }
    static void FaceFront(char[,] pose,char[,] front,int direction,int dx,int dy){
        const int headRows=40;
        int headY=dy+1;
        int shoulderY=headY+headRows;
        for(int y=0;y<shoulderY;y++)
            for(int x=0;x<64;x++)pose[x,y]='.';
        for(int y=0;y<headRows;y++)
            for(int x=1;x<63;x++)pose[x+dx,y+headY]=front[x,y];

        // Move the chin and shoulders together so the neck stays two rows tall.
        for(int row=0;row<SideShoulders.Length;row++){
            int y=shoulderY+row;
            for(int x=0;x<64;x++)pose[x,y]='.';
            string ink=SideShoulders[row];
            for(int x=0;x<ink.Length;x++){
                int profileX=26+2*row+x;
                int targetX=(direction==1?profileX:64-profileX)+dx;
                pose[targetX,y]=ink[x];
            }
        }
        BodyContour(pose);
    }
    public static void Apply(string sourceDir){
        string root=Path.GetFullPath(Path.Combine(sourceDir,"..",".."));
        var front=Master(Read(Path.Combine(sourceDir,"base","front.grid.txt")),0);
        for(int d=0;d<4;d++){
            string direction=Dirs[d];
            var detail=d==0?front:Master(Read(Path.Combine(sourceDir,"base",direction+".grid.txt")),d);
            bool lateral=d==1||d==2;
            string idle=d==0?Path.Combine(root,"source","01-hansung-nyang.grid.txt"):Path.Combine(root,"hansung-nyang-walk-v1","source","idle-"+direction+".grid.txt");
            var idlePose=detail;
            if(lateral){
                idlePose=(char[,])detail.Clone();
                FaceFront(idlePose,front,d,0,0);
            }
            Save(idlePose,idle);
            int[] wx=d==0||d==3?new[]{-1,0,1,0}:d==1?new[]{0,-1,0,1}:new[]{0,1,0,-1};int[] wy={0,1,0,1};
            for(int f=0;f<4;f++){
                string path=Path.Combine(root,"hansung-nyang-walk-v1","source",direction+"-"+f+".grid.txt");var a=Read(path);
                StampWalk(a,detail,wx[f],wy[f],d);
                Feet(a,54+wy[f]);
                if(lateral)FaceFront(a,front,d,wx[f],wy[f]);
                Save(a,path);
            }
        }
        Console.WriteLine("Updated cat surfaces and matched the front head to the lateral shoulder motion.");
    }
}
'@
[DetailHansungNyangV1]::Apply($PSScriptRoot)
$nyangConnectedFriends=[System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
& (Join-Path $nyangConnectedFriends 'hansung-nyang-spit-v1/source/author-spit.ps1') -FriendsRoot $nyangConnectedFriends
