param()
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
$editorExportReferences=@([System.Drawing.Bitmap].Assembly.Location,[System.Drawing.Color].Assembly.Location,[System.Console].Assembly.Location)
foreach($editorExportDependency in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()){$editorExportReferences += [System.Reflection.Assembly]::Load($editorExportDependency).Location}
$editorAtlas=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'atlas.json') -Raw | ConvertFrom-Json
$editorPaletteSymbols=-join @($editorAtlas.palette | ForEach-Object {$_.symbol})
$editorPaletteRgb=@($editorAtlas.palette | ForEach-Object {[Convert]::ToInt32($_.hex.TrimStart('#'),16)})
Add-Type -ReferencedAssemblies $editorExportReferences -TypeDefinition @'
using System;
using System.IO;
using System.Drawing;
using System.Drawing.Imaging;
public static class ExportVscodeBossV1 {
    const int Size=128;
    static Bitmap Scale(Bitmap source,int scale){
        var result=new Bitmap(source.Width*scale,source.Height*scale,PixelFormat.Format32bppArgb);
        for(int y=0;y<result.Height;y++)for(int x=0;x<result.Width;x++)result.SetPixel(x,y,source.GetPixel(x/scale,y/scale));
        return result;
    }
    static void Blit(Bitmap target,Bitmap source,int left,int top){for(int y=0;y<source.Height;y++)for(int x=0;x<source.Width;x++){var c=source.GetPixel(x,y);if(c.A!=0)target.SetPixel(left+x,top+y,c);}}
    static int Check(char[,] grid){
        var visited=new bool[Size,Size];var queue=new int[Size*Size];int parts=0,opaque=0;
        for(int y=0;y<Size;y++)for(int x=0;x<Size;x++){
            if(grid[x,y]=='.')continue;opaque++;
            if(x<4||x>=Size-4||y<4||y>=Size-4)throw new InvalidDataException("Sprite exceeds4px padding at "+x+","+y);
            if((grid[x-1,y]=='.'||grid[x+1,y]=='.'||grid[x,y-1]=='.'||grid[x,y+1]=='.')&&grid[x,y]!='K')throw new InvalidDataException("Unfinished outer outline");
            if(visited[x,y])continue;parts++;int read=0,write=1;queue[0]=y*Size+x;visited[x,y]=true;
            while(read<write){
                int p=queue[read++],px=p%Size,py=p/Size;int[] xx={px-1,px+1,px,px},yy={py,py,py-1,py+1};
                for(int d=0;d<4;d++)if(xx[d]>=0&&yy[d]>=0&&xx[d]<Size&&yy[d]<Size&&!visited[xx[d],yy[d]]&&grid[xx[d],yy[d]]!='.'){
                    visited[xx[d],yy[d]]=true;queue[write++]=yy[d]*Size+xx[d];
                }
            }
        }
        if(parts!=1)throw new InvalidDataException("Detached pixels/components: "+parts);
        if(opaque<3000||opaque>9000)throw new InvalidDataException("Unexpected sprite coverage");
        if(grid[64,68]!='F'||grid[64,71]!='F'||grid[63,69]!='K')throw new InvalidDataException("Cursor landmark changed");
        return opaque;
    }
    public static void Export(string root,string symbols,int[] rgb){
        string[] rows=File.ReadAllLines(Path.Combine(root,"source","idle-front.grid.txt"));
        if(rows.Length!=Size)throw new InvalidDataException("Expected128 rows");
        if(symbols.Length!=rgb.Length)throw new InvalidDataException("Palette mismatch");
        var grid=new char[Size,Size];var used=new bool[rgb.Length];
        using(var native=new Bitmap(Size,Size,PixelFormat.Format32bppArgb)){
            for(int y=0;y<Size;y++){
                if(rows[y].Length!=Size)throw new InvalidDataException("Expected128 columns on row "+y);
                for(int x=0;x<Size;x++){
                    char c=rows[y][x];grid[x,y]=c;if(c=='.')continue;int k=symbols.IndexOf(c);
                    if(k<0)throw new InvalidDataException("Unknown grid symbol "+c);used[k]=true;int color=rgb[k];
                    native.SetPixel(x,y,Color.FromArgb(255,(color>>16)&255,(color>>8)&255,color&255));
                }
            }
            int count=Check(grid);
            native.Save(Path.Combine(root,"idle-front-128.png"),ImageFormat.Png);
            using(var large=Scale(native,8)){
                for(int y=0;y<large.Height;y++)for(int x=0;x<large.Width;x++)if(large.GetPixel(x,y).ToArgb()!=native.GetPixel(x/8,y/8).ToArgb())throw new InvalidDataException("Mixed-size preview pixels");
                large.Save(Path.Combine(root,"idle-front-128-8x.png"),ImageFormat.Png);
            }
            // Player and boss are shown at exactly the same3x pixel scale.
            using(var player=new Bitmap(Path.GetFullPath(Path.Combine(root,"..","..","boogi-idle-64.png"))))
            using(var plate=new Bitmap(228,136,PixelFormat.Format32bppArgb)){
                for(int y=0;y<plate.Height;y++)for(int x=0;x<plate.Width;x++)plate.SetPixel(x,y,Color.FromArgb(42,46,52));
                Blit(plate,player,10,68);Blit(plate,native,88,4);
                using(var preview=Scale(plate,3))preview.Save(Path.Combine(root,"size-preview.png"),ImageFormat.Png);
            }
            using(var saved=new Bitmap(Path.Combine(root,"idle-front-128.png")))for(int y=0;y<Size;y++)for(int x=0;x<Size;x++){
                var c=saved.GetPixel(x,y);if(c.A!=0&&c.A!=255)throw new InvalidDataException("Fractional alpha");
                if(c.ToArgb()!=native.GetPixel(x,y).ToArgb())throw new InvalidDataException("PNG differs from native master");
            }
            int paletteCount=0;foreach(bool entry in used)if(entry)paletteCount++;
            Console.WriteLine("PASS: native128x128, "+count+" opaque pixels, "+paletteCount+" palette colors, binary alpha,4px padding, connected outline, no detached pixels, exact8x blocks.");
        }
    }
}
'@
[ExportVscodeBossV1]::Export($PSScriptRoot,$editorPaletteSymbols,$editorPaletteRgb)
