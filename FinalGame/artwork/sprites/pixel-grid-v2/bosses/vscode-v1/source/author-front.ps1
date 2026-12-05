param([switch]$RebuildMaster)
$ErrorActionPreference='Stop'
$editorGrid=Join-Path $PSScriptRoot 'idle-front.grid.txt'
if((Test-Path -LiteralPath $editorGrid) -and !$RebuildMaster){
    throw 'The editable128px master exists. Use ../export-boss.ps1, or explicitly use -RebuildMaster to restore the authored design.'
}
Add-Type -TypeDefinition @'
using System;
using System.IO;
public static class AuthorVscodeBoss128 {
    const int Size=128;
    const string Colors="KNSdmgeBHwFfrRtabopqui";
    static char[,] a=new char[Size,Size];
    static bool Screen(int x,int y){
        return x>=40&&x<=91&&y>=65&&y<=94&&!(y>=92&&x>84)&&"abopquBH".IndexOf(a[x,y])<0&&a[x,y]!='.';
    }
    static void Dot(int x,int y,char c,bool screen=false){
        if(x<=0||y<=0||x>=Size-1||y>=Size-1||a[x,y]=='.')return;
        if(screen&&!Screen(x,y))return;
        if(a[x-1,y]=='.'||a[x+1,y]=='.'||a[x,y-1]=='.'||a[x,y+1]=='.')return;
        a[x,y]=c;
    }
    static void Line(int x0,int y0,int x1,int y1,char c,bool screen=false){
        int dx=Math.Abs(x1-x0),sx=x0<x1?1:-1,dy=-Math.Abs(y1-y0),sy=y0<y1?1:-1,err=dx+dy;
        while(true){Dot(x0,y0,c,screen);if(x0==x1&&y0==y1)break;int twice=2*err;if(twice>=dy){err+=dy;x0+=sx;}if(twice<=dx){err+=dx;y0+=sy;}}
    }
    static void Path(char c,int[] xy,bool screen=false,int ox=0,int oy=0){for(int i=2;i<xy.Length;i+=2)Line(xy[i-2]+ox,xy[i-1]+oy,xy[i]+ox,xy[i+1]+oy,c,screen);}
    static void Clusters(string family,int passes){
        for(int pass=0;pass<passes;pass++){
            var old=(char[,])a.Clone();
            for(int y=5;y<Size-5;y++)for(int x=5;x<Size-5;x++){
                char current=old[x,y];if(family.IndexOf(current)<0)continue;int own=0;var counts=new int[Colors.Length];
                for(int yy=y-1;yy<=y+1;yy++)for(int xx=x-1;xx<=x+1;xx++)if(xx!=x||yy!=y){char c=old[xx,yy];if(c==current)own++;int k=Colors.IndexOf(c);if(k>=0&&family.IndexOf(c)>=0)counts[k]++;}
                if(own>=2)continue;int best=0;for(int k=1;k<counts.Length;k++)if(counts[k]>counts[best])best=k;if(counts[best]>=3)a[x,y]=Colors[best];
            }
        }
    }
    static void Stamp(int left,int top,string[] rows){for(int y=0;y<rows.Length;y++)for(int x=0;x<rows[y].Length;x++)if(rows[y][x]!='.')Dot(left+x,top+y,rows[y][x]);}
    static void Editor(){
        // Keep the frame/chipped blue shell, and give the cracked screen clean native marks.
        for(int y=65;y<=94;y++)for(int x=40;x<=91;x++)if(Screen(x,y))a[x,y]='K';
        int[][] lines={new[]{42,68,47,68},new[]{42,71,45,71},new[]{48,75,59,75},new[]{43,78,51,78},new[]{54,78,66,78},new[]{43,81,59,81},new[]{42,84,47,84},new[]{53,88,63,88},new[]{82,78,88,78},new[]{78,81,86,81}};
        for(int i=0;i<lines.Length;i++)Line(lines[i][0],lines[i][1],lines[i][2],lines[i][3],i==1||i==6?'S':'i',true);
        int[] leftError={41,89,43,88,45,89,47,90,49,89,51,90,53,89,55,90,57,89,59,90,60,89};
        int[] rightError={69,89,71,88,73,87,75,88,77,87,79,88,81,89,83,88,85,89,87,88,89,89};
        Path('r',leftError,true,0,1);Path('r',rightError,true,0,1);Path('R',leftError,true);Path('R',rightError,true);
        Dot(43,88,'t',true);Dot(73,87,'t',true);Dot(83,88,'t',true);
        // Fractures are deliberate1px stepped edges with a darker recessed side.
        int[][] cracks={
            new[]{55,65,52,66,51,69,49,71,47,73,44,75,43,77,41,79,40,81},
            new[]{86,65,85,68,83,70,79,71,77,74,73,75,71,78,67,80,64,81},
            new[]{64,81,63,84,64,86,63,88,61,91,60,94},
            new[]{64,81,58,82,54,84,49,85,45,87,42,89,40,92},
            new[]{71,78,71,81,73,83,77,85,78,88,81,90,84,93}
        };
        foreach(var crack in cracks){Path('N',crack,true,1,0);Path('m',crack,true);}
        Line(52,66,51,68,'e',true);Line(78,72,77,74,'g',true);Line(54,84,51,85,'e',true);Line(63,88,62,90,'e',true);
        for(int y=67;y<=72;y++)Dot(64,y,y==67||y==72?'f':'F',true);
        // Quiet3x3 close glyphs and4x4 sidebar icons remain readable without tiny lettering.
        foreach(int x in new[]{49,62,75,88})Stamp(x,59,new[]{"g.g",".g.","g.g"});
        for(int y=66;y<=89;y++)for(int x=34;x<=38;x++)if(a[x,y]!='.'&&a[x,y]!='K')a[x,y]='d';
        Stamp(34,66,new[]{"ggg.","g.gg","g..g","gggg"});
        Stamp(34,72,new[]{".gg.","g..g",".gg.","g..."});
        Stamp(34,78,new[]{"g.g.","g.g.",".g..","g.g."});
        Stamp(34,84,new[]{"gg.g","gggg","g.gg","gggg"});
    }
    static void Highlights(){
        // Only short connected ridges: steel clamps, curved cables and worn blue hooks.
        Line(42,46,41,48,'m');Line(40,49,39,51,'e');Line(61,48,61,50,'g');
        Line(24,71,22,73,'e');Line(20,76,19,79,'m');Line(102,72,104,75,'e');Line(105,77,106,80,'m');
        Line(12,94,14,93,'q');Line(17,104,19,105,'e');Line(111,94,114,95,'q');Line(114,104,116,103,'e');
        Line(52,108,51,111,'m');Line(76,108,77,111,'m');
    }
    public static void Build(string source,string destination){
        var rows=File.ReadAllLines(source);if(rows.Length!=Size)throw new InvalidDataException("Expected128 rows");
        for(int y=0;y<Size;y++){if(rows[y].Length!=Size)throw new InvalidDataException("Expected128 columns");for(int x=0;x<Size;x++)a[x,y]=rows[y][x];}
        Clusters("abopqu",1);Clusters("NSdmeg",1);Editor();Highlights();
        var old=(char[,])a.Clone();for(int y=1;y<Size-1;y++)for(int x=1;x<Size-1;x++)if(old[x,y]!='.'&&(old[x-1,y]=='.'||old[x+1,y]=='.'||old[x,y-1]=='.'||old[x,y+1]=='.'))a[x,y]='K';
        for(int y=0;y<Size;y++){var row=new char[Size];for(int x=0;x<Size;x++)row[x]=a[x,y];rows[y]=new string(row);}File.WriteAllLines(destination,rows);
        Console.WriteLine("Authored128px VS Code master: folded logo, clean cursor/code, screen fractures and bundled cable hands.");
    }
}
'@
[AuthorVscodeBoss128]::Build((Join-Path $PSScriptRoot 'layout-128.grid.txt'),$editorGrid)
& (Join-Path (Split-Path $PSScriptRoot) 'export-boss.ps1')
