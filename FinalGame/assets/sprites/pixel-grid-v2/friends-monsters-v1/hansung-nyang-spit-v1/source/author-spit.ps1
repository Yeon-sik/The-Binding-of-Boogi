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
    static void Mouth(char[,] a,int f){
        var original=(char[,])a.Clone();
        for(int y=32;y<38;y++)
            for(int x=26;x<39;x++)
                if(original[x,y]!='.'&&!Edge(original,x,y)&&"gdlmt".IndexOf(original[x,y])<0)
                    a[x,y]=Skin(original,x,y);
        if(f==0)Paint(a,29,34,new[]{".KKKKK.","KccfFfK",".KKKKK."});
        if(f==1)Paint(a,28,32,new[]{"..KKKKK..",".KfKcfFK.","KcccccccK","KccEEcccK",".KcEeEcK.","..KKKKK.."});
        if(f==2)Paint(a,29,33,new[]{".KKKKK.","KfcccFK","KcEeeEK",".KEVeK.","..KKK.."});
    }
    static char Skin(char[,] a,int x,int y){
        for(int r=1;r<=4;r++)for(int j=-r;j<=r;j++)for(int i=-r;i<=r;i++){
            int px=x+i,py=y+j;if(px<1||px>62||py<1||py>62)continue;
            if("gdlm".IndexOf(a[px,py])>=0)return a[px,py];
        }
        return 'g';
    }
    static char[,] Pose(char[,] idle,int f){
        if(f==3)return (char[,])idle.Clone();
        var local=(char[,])idle.Clone();
        Mouth(local,f);
        int dy=f==2?1:-1;
        const int headBottom=38,fixedLower=44;
        var a=Blank(64);
        // Inverse integer sampling compresses/extends the neck without leaving empty rows.
        for(int y=0;y<64;y++){
            double weight=y<=headBottom?1:y>=fixedLower-1?0:(fixedLower-1-y)/(double)(fixedLower-1-headBottom);
            int sy=y-(int)Math.Round(dy*weight,MidpointRounding.AwayFromZero);
            if(sy<0||sy>=64)continue;
            for(int x=0;x<64;x++)a[x,y]=local[x,sy];
        }
        Contour(a);
        for(int y=fixedLower;y<64;y++)for(int x=0;x<64;x++)if(a[x,y]!=idle[x,y])throw new Exception("Lower body changed in front-"+f);
        return a;
    }

    public static void Make(string root){
        string target=Path.Combine(root,"hansung-nyang-spit-v1","source");
        var idle=Read(Path.Combine(root,"source","01-hansung-nyang.grid.txt"));
        for(int f=0;f<4;f++)Save(Pose(idle,f),Path.Combine(target,"front-"+f+".grid.txt"));
        Console.WriteLine("Rebuilt four forward spit frames with planted feet.");
    }
}
'@
[AuthorCatSpitConnectedV2]::Make($FriendsRoot)
