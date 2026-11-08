param([Parameter(Mandatory=$true)][string]$FriendsRoot)
$ErrorActionPreference='Stop'
Add-Type -TypeDefinition @'
using System;
using System.IO;
public static class AuthorCatSpitConnectedV2 {
    static char[,] Blank(int n){var a=new char[n,n];for(int y=0;y<n;y++)for(int x=0;x<n;x++)a[x,y]='.';return a;}
    static char[,] Read(string path){var r=File.ReadAllLines(path);var a=Blank(r.Length);for(int y=0;y<r.Length;y++){if(r[y].Length!=r.Length)throw new Exception("Grid dimensions");for(int x=0;x<r.Length;x++)a[x,y]=r[y][x];}return a;}
    static void Save(char[,] a,string path){int n=a.GetLength(0);var rows=new string[n];for(int y=0;y<n;y++){var row=new char[n];for(int x=0;x<n;x++)row[x]=a[x,y];rows[y]=new string(row);}File.WriteAllLines(path,rows);}
    static bool Edge(char[,] a,int x,int y){return a[x-1,y]=='.'||a[x+1,y]=='.'||a[x,y-1]=='.'||a[x,y+1]=='.';}
    static void Contour(char[,] a){int n=a.GetLength(0);var b=(char[,])a.Clone();for(int y=1;y<n-1;y++)for(int x=1;x<n-1;x++)if(b[x,y]!='.'&&Edge(b,x,y))a[x,y]='K';}
    static void Paint(char[,] a,int x,int y,string[] pattern){for(int yy=0;yy<pattern.Length;yy++)for(int xx=0;xx<pattern[yy].Length;xx++)if(pattern[yy][xx]!='.')a[x+xx,y+yy]=pattern[yy][xx];}
    static string[] Mirror(string[] pattern){var result=new string[pattern.Length];for(int y=0;y<pattern.Length;y++){var row=pattern[y].ToCharArray();Array.Reverse(row);result[y]=new string(row);}return result;}
    static void ClearMouth(char[,] a,int x,int y,int w,int h,int d){var original=(char[,])a.Clone();for(int yy=y;yy<y+h;yy++)for(int xx=x;xx<x+w;xx++)if(original[xx,yy]!='.'&&!Edge(original,xx,yy))a[xx,yy]="gdlmt".IndexOf(original[xx,yy])>=0?original[xx,yy]:Skin(original,xx,yy);}
    static void Mouth(char[,] a,int d,int f){
        if(d==3||f==3)return;
        if(d==0){ClearMouth(a,26,32,13,6,d);
            if(f==0)Paint(a,29,34,new[]{".KKKKK.","KccfFfK",".KKKKK."});
            if(f==1)Paint(a,28,32,new[]{"..KKKKK..",".KfKcfFK.","KcccccccK","KccEEcccK",".KcEeEcK.","..KKKKK.."});
            if(f==2)Paint(a,29,33,new[]{".KKKKK.","KfcccFK","KcEeeEK",".KEVeK.","..KKK.."});
        }else{
            ClearMouth(a,d==1?18:40,33,8,8,d);
            string[] pattern=f==0?new[]{"....KKK.","...KfFK.","....KKK."}:f==1?new[]{"..KKKK..",".KFcfcK.","KcccccK.","KcEeccK.",".KEeeK..","..KFK...","...K...."}:new[]{"..KKKK..",".KcFcK..","KcEeVK..",".KEeeK..","..KKK..."};
            if(d==2)pattern=Mirror(pattern);Paint(a,d==1?18:40,f==1?33:34,pattern);
        }
    }
    static char Skin(char[,] a,int x,int y){
        for(int r=1;r<=4;r++)for(int j=-r;j<=r;j++)for(int i=-r;i<=r;i++){
            int px=x+i,py=y+j;if(px<1||px>62||py<1||py>62)continue;
            if("gdlm".IndexOf(a[px,py])>=0)return a[px,py];
        }
        return 'g';
    }
    static char[,] Pose(char[,] idle,int d,int f){
        if(f==3)return (char[,])idle.Clone();
        var local=(char[,])idle.Clone();Mouth(local,d,f);
        int dx=0,dy=0;
        if(d==0)dy=f==2?1:-1;
        else if(d==3){dx=f==1?-1:0;dy=f==2?-1:1;}
        else{int face=d==1?-1:1;dx=f==2?face:-face;dy=f==1?1:0;}
        int headBottom=d==0?38:42,fixedLower=d==0?44:48;
        var a=Blank(64);
        // Inverse integer sampling compresses/extends the neck without leaving empty rows.
        for(int y=0;y<64;y++){
            double weight=y<=headBottom?1:y>=fixedLower-1?0:(fixedLower-1-y)/(double)(fixedLower-1-headBottom);
            int ox=(int)Math.Round(dx*weight,MidpointRounding.AwayFromZero),oy=(int)Math.Round(dy*weight,MidpointRounding.AwayFromZero);
            for(int x=0;x<64;x++){int sx=x-ox,sy=y-oy;if(sx>=0&&sx<64&&sy>=0&&sy<64)a[x,y]=local[sx,sy];}
        }
        Contour(a);
        for(int y=fixedLower;y<64;y++)for(int x=0;x<64;x++)if(a[x,y]!=idle[x,y])throw new Exception("Lower body changed in "+d+" "+f);
        return a;
    }

    public static void Make(string root){string target=Path.Combine(root,"hansung-nyang-spit-v1","source");string[] directions={"front","left","right","up"};
        for(int d=0;d<4;d++){string path=d==0?Path.Combine(root,"source","01-hansung-nyang.grid.txt"):Path.Combine(root,"hansung-nyang-walk-v1","source","idle-"+directions[d]+".grid.txt");var idle=Read(path);for(int f=0;f<4;f++)Save(Pose(idle,d,f),Path.Combine(target,directions[d]+"-"+f+".grid.txt"));}
        Console.WriteLine("Rebuilt 16 spit frames with a connected neck and fixed lower body; projectiles retained.");
    }
}
'@
[AuthorCatSpitConnectedV2]::Make($FriendsRoot)
