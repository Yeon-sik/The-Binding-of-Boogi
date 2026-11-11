param([switch]$RebuildMaster)
$ErrorActionPreference='Stop'
$claudeGridPath=Join-Path $PSScriptRoot 'idle-front.grid.txt'
if((Test-Path -LiteralPath $claudeGridPath) -and !$RebuildMaster){
    throw 'The editable master exists. Use ../export-boss.ps1, or explicitly use -RebuildMaster to restore the authored128px design.'
}
Add-Type -TypeDefinition @'
using System;
using System.IO;
public static class AuthorClaudeBoss128 {
    const int Size=128;
    const string Colors="KNcmgFfbrRotavupqhijs";
    static char[,] a=new char[Size,Size];
    static bool Inside(int x,int y,int[] xy){
        bool inside=false;double px=x+0.5,py=y+0.5;
        for(int i=0,j=xy.Length-2;i<xy.Length;j=i,i+=2){double ax=xy[i],ay=xy[i+1],bx=xy[j],by=xy[j+1];if((ay>py)!=(by>py)&&px<(bx-ax)*(py-ay)/(by-ay)+ax)inside=!inside;}
        return inside;
    }
    static void Dot(int x,int y,char c,int[] clip=null){
        if(x<1||y<1||x>=Size-1||y>=Size-1||a[x,y]=='.')return;
        if(clip!=null&&(a[x,y]=='K'||!Inside(x,y,clip)))return;
        if(a[x-1,y]=='.'||a[x+1,y]=='.'||a[x,y-1]=='.'||a[x,y+1]=='.')return;
        a[x,y]=c;
    }
    static void Line(int x0,int y0,int x1,int y1,char c,int[] clip=null){
        int dx=Math.Abs(x1-x0),sx=x0<x1?1:-1,dy=-Math.Abs(y1-y0),sy=y0<y1?1:-1,err=dx+dy;
        while(true){Dot(x0,y0,c,clip);if(x0==x1&&y0==y1)break;int twice=2*err;if(twice>=dy){err+=dy;x0+=sx;}if(twice<=dx){err+=dx;y0+=sy;}}
    }
    static void GroupClusters(string family,int passes){
        for(int pass=0;pass<passes;pass++){
            var old=(char[,])a.Clone();
            for(int y=5;y<Size-5;y++)for(int x=5;x<Size-5;x++){
                char current=old[x,y];if(family.IndexOf(current)<0)continue;
                int own=0;var count=new int[Colors.Length];
                for(int yy=y-1;yy<=y+1;yy++)for(int xx=x-1;xx<=x+1;xx++)if(xx!=x||yy!=y){
                    char c=old[xx,yy];if(c==current)own++;int k=Colors.IndexOf(c);if(k>=0&&family.IndexOf(c)>=0)count[k]++;
                }
                if(own>=2)continue;int best=0;for(int k=1;k<count.Length;k++)if(count[k]>count[best])best=k;
                if(count[best]>=3)a[x,y]=Colors[best];
            }
        }
    }
    static void Panel(int[] xy,int[] bars,int dotsX,int dotsY,int markX,int markY){
        int top=Size,bottom=0;for(int i=1;i<xy.Length;i+=2){top=Math.Min(top,xy[i]);bottom=Math.Max(bottom,xy[i]);}
        for(int y=top;y<=bottom;y++){
            int left=Size,right=0;for(int x=1;x<Size-1;x++)if(Inside(x,y,xy)){left=Math.Min(left,x);right=Math.Max(right,x);}
            for(int x=left;x<=right;x++)if(Inside(x,y,xy)&&a[x,y]!='.'&&a[x,y]!='K'){
                char c='h';if(x-left<=1)c='p';if(right-x<=2||y>=bottom-2)c='q';if(y<=top+1)c='s';Dot(x,y,c,xy);
            }
        }
        for(int k=0;k<bars.Length;k+=4)Line(bars[k],bars[k+1],bars[k+2],bars[k+3],k==0?'f':'i',xy);
        for(int k=0;k<3;k++)Dot(dotsX+k*2,dotsY,'f',xy);
        if(markX>=0){Line(markX,markY,markX+2,markY,'R',xy);Line(markX,markY,markX,markY+2,'r',xy);}
    }
    static void Details(){
        GroupClusters("otaj",2);GroupClusters("Ncmgqphijs",2);
        // Seven separately placed paragraphs follow the actual drape of the concept.
        Panel(new[]{41,57,58,56,58,63,55,68,41,69,35,67,36,64,39,60},new[]{43,60,51,59,41,63,52,61,40,65,46,64},48,66,41,58);
        Panel(new[]{73,59,83,61,89,64,94,70,88,71,84,73,75,69,72,65},new[]{76,63,82,63,76,66,86,66,78,68,84,68},85,70,75,61);
        Panel(new[]{51,72,65,70,70,72,71,78,66,82,53,81,49,78},new[]{55,74,64,73,55,77,65,76,55,79,61,78},64,79,53,73);
        Panel(new[]{64,84,73,81,81,84,84,90,82,94,70,92,62,91},new[]{67,86,77,85,67,89,79,87},75,91,-1,-1);
        Panel(new[]{39,88,49,86,53,90,52,98,49,101,43,102,36,105,35,100,37,93},new[]{40,92,48,91,39,95,48,94,38,98,44,97},45,99,39,89);
        Panel(new[]{81,96,89,97,93,102,95,108,89,107,86,109,79,105,77,101},new[]{82,100,88,101,82,103,90,104},85,106,81,98);
        Panel(new[]{56,107,65,105,71,108,74,115,70,120,64,118,61,122,54,115},new[]{58,110,66,109,59,113,68,112,58,116,64,115},65,117,57,108);
        // The single eye has one square pupil; clean the rim without adding another face.
        Dot(65,33,'K');Dot(66,33,'F');Dot(67,33,'F');Dot(66,34,'F');Dot(67,34,'F');Dot(66,35,'f');Dot(67,35,'f');
        Line(59,37,62,38,'v');Line(63,38,67,38,'a');
        // Grouped knuckle highlights make the fingers readable against the dark robe.
        Line(23,93,22,96,'m');Line(22,96,20,98,'m');Dot(24,95,'q');Dot(21,96,'g');
        Line(103,92,105,94,'m');Line(105,94,107,97,'m');Line(104,96,102,99,'m');Dot(104,94,'g');
        // Keep highlights as short clusters along the bent rays and long cloth folds.
        Line(62,8,65,7,'u');Line(63,9,64,8,'t');
        Line(53,51,52,53,'t');Line(82,49,84,50,'t');
        Line(43,77,41,80,'m');Line(76,78,79,82,'m');Line(53,98,52,101,'h');
    }
    public static void Build(string source,string destination){
        var rows=File.ReadAllLines(source);if(rows.Length!=Size)throw new InvalidDataException("Expected128 layout rows");
        for(int y=0;y<Size;y++){if(rows[y].Length!=Size)throw new InvalidDataException("Expected128 layout columns");for(int x=0;x<Size;x++)a[x,y]=rows[y][x];}
        Details();var old=(char[,])a.Clone();for(int y=1;y<Size-1;y++)for(int x=1;x<Size-1;x++)if(old[x,y]!='.'&&(old[x-1,y]=='.'||old[x+1,y]=='.'||old[x,y-1]=='.'||old[x,y+1]=='.'))a[x,y]='K';
        for(int y=0;y<Size;y++){var row=new char[Size];for(int x=0;x<Size;x++)row[x]=a[x,y];rows[y]=new string(row);}File.WriteAllLines(destination,rows);
        Console.WriteLine("Rebuilt128px Claude master: reference silhouette, native cloth clusters, seven clean panels, eye and knuckles.");
    }
}
'@
[AuthorClaudeBoss128]::Build((Join-Path $PSScriptRoot 'layout-128.grid.txt'),$claudeGridPath)
& (Join-Path (Split-Path $PSScriptRoot) 'export-boss.ps1')
