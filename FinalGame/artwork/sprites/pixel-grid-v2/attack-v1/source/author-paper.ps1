param([switch]$RebuildMaster)
$ErrorActionPreference='Stop'
Add-Type -TypeDefinition @'
using System;
using System.IO;
public static class BoogiPaperAuthor {
    static char[,] Read(string path){var lines=File.ReadAllLines(path);if(lines.Length!=16)throw new Exception("Expected16 rows");var a=new char[16,16];for(int y=0;y<16;y++){if(lines[y].Length!=16)throw new Exception("Expected16 columns");for(int x=0;x<16;x++)a[x,y]=lines[y][x];}return a;}
    static void Save(char[,] a,string path){var lines=new string[16];for(int y=0;y<16;y++){var row=new char[16];for(int x=0;x<16;x++)row[x]=a[x,y];lines[y]=new string(row);}File.WriteAllLines(path,lines);}
    static void Paint(char[,] a,int x,int y,params string[] rows){for(int j=0;j<rows.Length;j++)for(int i=0;i<rows[j].Length;i++)if(rows[j][i]!='.'&&a[x+i,y+j]!='.')a[x+i,y+j]=rows[j][i];}
    static char[,] Master(){
        var a=new char[16,16];for(int y=0;y<16;y++)for(int x=0;x<16;x++)a[x,y]='.';
        int[] spans={6,9,4,11,3,12,2,12,2,13,1,14,1,14,1,14,2,14,2,13,3,13,3,12,5,10,6,9};
        for(int y=1;y<=14;y++)for(int x=spans[(y-1)*2];x<=spans[(y-1)*2+1];x++)a[x,y]='F';
        // Broad connected paper planes and three short creases, with no scattered texture.
        Paint(a,5,3,".fff...","ffgff..",".fgfff.","..gmfff","...gfff","..fgfff",".fgffff","fgffff.");
        Paint(a,10,4,".g..","gf..","mfff","gfff",".gfg","..mg",".ffg","ffgg");
        Paint(a,4,9,".fffffff","ffFFFFfg","fFFFFfgg",".ffgfgg.","..fggg..");
        // Pale paper faces, with a few broken blue print marks wrapped around the crease.
        for(int y=1;y<15;y++)for(int x=1;x<15;x++)if(a[x,y]=='f')a[x,y]='F';
        Paint(a,3,5,".SS.","..S.");
        var old=(char[,])a.Clone();for(int y=1;y<15;y++)for(int x=1;x<15;x++)if(old[x,y]!='.'&&(old[x-1,y]=='.'||old[x+1,y]=='.'||old[x,y-1]=='.'||old[x,y+1]=='.'))a[x,y]='K';
        return a;
    }
    public static void Build(string root,bool rebuild){
        string master=Path.Combine(root,"paper-ball-master.grid.txt");if(rebuild||!File.Exists(master))Save(Master(),master);
        var a=Read(master);for(int phase=0;phase<4;phase++){
            Save(a,Path.Combine(root,"paper-ball-"+phase+".grid.txt"));
            var rotated=new char[16,16];for(int y=0;y<16;y++)for(int x=0;x<16;x++)rotated[15-y,x]=a[x,y];a=rotated;
        }
        Console.WriteLine("Authored native16x16 crumpled paper with4 exact-grid quarter turns.");
    }
}
'@
[BoogiPaperAuthor]::Build($PSScriptRoot,$RebuildMaster.IsPresent)
$paperFrames=@()
for($paperPhase=0;$paperPhase -lt 4;$paperPhase++){
    $paperFrames += [ordered]@{index=$paperPhase;file="paper-ball-$paperPhase.png";source="source/paper-ball-$paperPhase.grid.txt";rect=[ordered]@{x=16*$paperPhase;y=0;width=16;height=16};durationMs=80}
}
[ordered]@{schemaVersion=1;id='boogi-crumpled-paper';frameWidth=16;frameHeight=16;anchor=@(8,8);columns=4;rows=1;loop=$true;frameDurationMs=80;totalDurationMs=320;quarterTurnDegrees=90;image='paper-ball.png';sheet='paper-ball-sheet.png';preview='paper-ball-preview.gif';throwPreview='paper-throw-preview.gif';throwPreviewPlaybackRate=0.5;sizePreview='paper-ball-size-preview.png';sourceMaster='source/paper-ball-master.grid.txt';sourceAuthor='source/author-paper.ps1';paletteSymbols='KNSHBFfbrRgmoc';frames=$paperFrames} | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath (Join-Path (Split-Path $PSScriptRoot) 'paper-ball.json') -Encoding UTF8
