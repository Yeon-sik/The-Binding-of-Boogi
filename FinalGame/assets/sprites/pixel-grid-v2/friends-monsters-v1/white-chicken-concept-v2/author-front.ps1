param()
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
$chickenRestoreRefs=@([System.Drawing.Bitmap].Assembly.Location,[System.Drawing.Color].Assembly.Location,[System.Console].Assembly.Location)
foreach($chickenRestoreDep in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()){$chickenRestoreRefs += [System.Reflection.Assembly]::Load($chickenRestoreDep).Location}
Add-Type -ReferencedAssemblies $chickenRestoreRefs -TypeDefinition @'
using System;
using System.IO;
using System.Drawing;
using System.Drawing.Imaging;
public static class RestoreChickenFirstConceptV2 {
    const string Symbols="KNSHBFfbrRgmocEeVdltpu";
    static readonly int[] Rgb={0x0A0F1E,0x273152,0x404D76,0x7796C1,0xA7BBD7,0xFFEDD8,0xDCC1AB,0xAF8B77,0xA53C51,0x6F2A3E,0x8B8996,0x545265,0x7F865C,0x35272F,0x2F4839,0x6F9159,0xBCCD83,0x737482,0xA4A4AE,0x8A8C7B,0xC7C7BC,0xD9D6C9};
    static char[,] Read(string path){var rows=File.ReadAllLines(path);if(rows.Length!=64)throw new Exception("Expected64 rows");var a=new char[64,64];for(int y=0;y<64;y++){if(rows[y].Length!=64)throw new Exception("Expected64 columns");for(int x=0;x<64;x++)a[x,y]=rows[y][x];}return a;}
    static bool Edge(char[,] a,int x,int y){return a[x-1,y]=='.'||a[x+1,y]=='.'||a[x,y-1]=='.'||a[x,y+1]=='.';}
    static bool BlueZone(int x,int y){return x>=15&&x<=23&&y>=23&&y<=35||x>=26&&x<=40&&y>=32&&y<=40||y>=50;}
    static bool Bone(char c){return "pulgdot".IndexOf(c)>=0;}
    static void Paint(char[,] a,int x,int y,params string[] rows){for(int j=0;j<rows.Length;j++)for(int i=0;i<rows[j].Length;i++)if(rows[j][i]!='.'&&Bone(a[x+i,y+j]))a[x+i,y+j]=rows[j][i];}
    static void Stamp(char[,] a,int x,int y,params string[] rows){for(int j=0;j<rows.Length;j++)for(int i=0;i<rows[j].Length;i++)if(rows[j][i]!='.'&&a[x+i,y+j]!='.')a[x+i,y+j]=rows[j][i];}
    static void Volume(char[,] a,int x0,int y0,int x1,int y1,bool head){
        var old=(char[,])a.Clone();var bottoms=new int[64];
        for(int x=x0;x<=x1;x++){bottoms[x]=y0;for(int y=y0;y<=y1;y++)if(old[x,y]!='.')bottoms[x]=y;}
        for(int y=y0;y<=y1;y++){
            int left=x1,right=x0;for(int x=x0;x<=x1;x++)if(old[x,y]!='.'){left=Math.Min(left,x);right=Math.Max(right,x);}
            for(int x=left;x<=right;x++)if(Bone(old[x,y])){
                int depth=bottoms[x]-y;char c='p';
                if(x-left<3&&y<y0+(head?14:10))c='u';
                if(right-x<3)c='l';if(right-x<2)c='g';
                if(!head&&depth<4)c='l';if(!head&&depth<2)c='g';a[x,y]=c;
            }
        }
    }
    static void Contour(char[,] a){var old=(char[,])a.Clone();for(int y=1;y<63;y++)for(int x=1;x<63;x++)if(old[x,y]!='.'&&Edge(old,x,y))a[x,y]='K';}
    static bool WingRegion(int x,int y){return x>=14&&x<=26&&y>=30&&y<=45||x>=38&&x<=50&&y>=33&&y<=47;}
    static bool NeckRegion(int x,int y){return x>=24&&x<=41&&y>=26&&y<=32;}
    static void SmoothFrontNeck(char[,] a){
        var old=(char[,])a.Clone();int[] spans={27,37,28,36,29,36,30,35,30,35,29,36,27,38};
        for(int y=26;y<=32;y++){
            int left=spans[(y-26)*2],right=spans[(y-26)*2+1];
            for(int x=24;x<=41;x++)a[x,y]='.';
            for(int x=left;x<=right;x++){
                char c=x==left||x==right?'K':x==left+1?'u':x==right-1?'g':'p';
                if(y<=28&&x>left&&x<right&&old[x,y]!='.')c=old[x,y];
                a[x,y]=c;
            }
        }
        a[31,29]='r';a[32,29]='r';a[31,30]='R';a[32,30]='r';a[32,31]='R';a[35,32]='t';
    }
    static void ReplaceRows(char[,] a,int x,int y,params string[] rows){for(int j=0;j<rows.Length;j++)for(int i=0;i<rows[j].Length;i++)a[x+i,y+j]=rows[j][i];}
    static void NaturalWings(char[,] a){
        // Author actual 64px clusters: a bent raised wing and a folded resting wing.
        // Open shoulder roots join the chest; dark navy insets separate wing and feather layers.
        ReplaceRows(a,15,32,
            "..KuuKK..Kp",
            ".KuuppK.Kpp",
            ".KupplgKppp",
            ".Kuuplppppp",
            ".KluuppuppN",
            "..KluuppplN",
            "..KlRppppNp",
            "...KlrpNlNp",
            "....KlgpNpt",
            ".....KgNtoo",
            "......Kptoo",
            "......Klooo");
        ReplaceRows(a,39,35,
            "ppplgK.....",
            "pNupppK....",
            "ppNupplK...",
            "pppNuppK...",
            "pppNupplK..",
            "ppppNpplK..",
            "pppNpplK...",
            "pppNpNlK...",
            "ppNpNlK....",
            "plNlNpK....",
            "llggK......",
            "lgK........");
    }
    static Bitmap Render(char[,] a){var b=new Bitmap(64,64,PixelFormat.Format32bppArgb);for(int y=0;y<64;y++)for(int x=0;x<64;x++)if(a[x,y]!='.'){int p=Symbols.IndexOf(a[x,y]);if(p<0)throw new Exception("Unknown pixel symbol");int c=Rgb[p];b.SetPixel(x,y,Color.FromArgb(255,(c>>16)&255,(c>>8)&255,c&255));}return b;}
    static Bitmap Scale(Bitmap b,int scale){var r=new Bitmap(b.Width*scale,b.Height*scale,PixelFormat.Format32bppArgb);for(int y=0;y<r.Height;y++)for(int x=0;x<r.Width;x++)r.SetPixel(x,y,b.GetPixel(x/scale,y/scale));return r;}
    static void Validate(char[,] a,char[,] original,char[,] beforeWings){
        var seen=new bool[4096];var queue=new int[4096];int total=0,parts=0;
        for(int y=0;y<64;y++)for(int x=0;x<64;x++){
            if(!WingRegion(x,y)&&!NeckRegion(x,y)&&a[x,y]!=beforeWings[x,y])throw new Exception("Protected pixel changed at "+x+","+y);
            if(!WingRegion(x,y)&&!NeckRegion(x,y)&&(a[x,y]=='.')!=(original[x,y]=='.'))throw new Exception("Protected silhouette changed");if(a[x,y]=='.')continue;total++;
            if(x<4||x>=60||y<4||y>=60)throw new Exception("Insufficient padding");
            if(Edge(a,x,y)&&a[x,y]!='K')throw new Exception("Open outline");
            if(seen[y*64+x])continue;parts++;int first=0,last=1;queue[0]=y*64+x;seen[y*64+x]=true;
            while(first<last){int q=queue[first++],px=q%64,py=q/64;int[] xx={px-1,px+1,px,px},yy={py,py,py-1,py+1};for(int k=0;k<4;k++){int n=yy[k]*64+xx[k];if(!seen[n]&&a[xx[k],yy[k]]!='.'){seen[n]=true;queue[last++]=n;}}}
        }
        if(parts!=1||total==0)throw new Exception("Detached pixels");
        if(a[29,18]!='r'||a[35,18]!='R'||a[34,18]!='F'||a[31,24]!='F'||a[33,26]!='F'||a[31,27]!='F')throw new Exception("Restored eye or tooth detail was lost");
    }
    public static void Build(string root){
        var original=Read(Path.Combine(root,"source","original-front.grid.txt"));var a=(char[,])original.Clone();
        for(int y=13;y<50;y++)for(int x=4;x<60;x++)if(a[x,y]!='.'){
            bool blue="NSHB".IndexOf(a[x,y])>=0;
            if(y<=32&&x>=26&&x<=39)a[x,y]=Edge(original,x,y)?'K':'p';
            else if(!blue&&(!BlueZone(x,y)||a[x,y]!='K'))a[x,y]=Edge(original,x,y)?'K':'p';
        }
        Volume(a,26,13,39,32,true);Volume(a,16,32,48,49,false);
        Paint(a,29,14,".oo.","ooo.","o...");
        Paint(a,23,40,"..to..",".toot.","tooot.","oot...",".ot...","..t...");
        Paint(a,34,30,".ot","too",".o.");Paint(a,43,37,"ot.",".ot","..t");
        Paint(a,42,38,"ll.","lgg","ggm",".mg");
        // Clear old facial fragments, then redraw exactly one stitched eye and one round cloudy eye.
        Stamp(a,27,16,"RgggR","gRgrg","ggrgg","grgRg","Rgggr");
        Stamp(a,32,16,"gKKKg","KFFFK","KFFRK","KFFFK","gKKKg");
        Stamp(a,31,21,".K.","K.K");
        Stamp(a,28,22,"....mK...","..mmKKm..",".mKFKKKm.","mKKKKKKKm","mKKKKFKm.",".mKFKmm..","..mmm....");
        Stamp(a,30,29,"rR","rr",".R");Stamp(a,34,28,"R.","rR","R.");
        Stamp(a,19,38,"R.","rR","R.");Stamp(a,36,42,"..R..","..rR.",".rR..","RrR..","R....");
        for(int y=33;y<=40;y++)for(int x=26;x<=40;x++)if(a[x,y]!='.'&&!Edge(original,x,y)&&"KNSHB".IndexOf(original[x,y])>=0)a[x,y]='p';
        Stamp(a,26,33,"KKKK...KKKK","KHSSKNKSSHK","KSSSNHNSSSK","KSSSKNKSSK.",".KSSKKSSK..",".KSK..KK...","..KK.......");
        // Keep the short shaft, bow, face and legs at their original native positions.
        for(int y=24;y<=29;y++)for(int x=16;x<=22;x++)if(a[x,y]!='.'&&!Edge(original,x,y))a[x,y]=x+y<44?'H':'S';
        Stamp(a,18,25,"BK",".K");Stamp(a,18,27,"KK","K.");Stamp(a,18,34,"pKKp");
        // Connected feather planes on the final grid, with two short overlapping belly tips.
        Paint(a,29,40,".uuup..","uuFFup.","uuFuuup",".uuuupp","..uuppp","...pppp");
        Paint(a,29,45,"ppppplll","lpppllll","glpplgll","gglggggg");
        Paint(a,25,44,"llp","lpp","lgp");
        Paint(a,34,39,".ot.",".oot","too.","ot..");
        Contour(a);var beforeWings=(char[,])a.Clone();NaturalWings(a);SmoothFrontNeck(a);Contour(a);Validate(a,original,beforeWings);
        var rows=new string[64];for(int y=0;y<64;y++){var line=new char[64];for(int x=0;x<64;x++)line[x]=a[x,y];rows[y]=new string(line);}File.WriteAllLines(Path.Combine(root,"source","front.grid.txt"),rows);
        using(var b=Render(a)){
            b.Save(Path.Combine(root,"front-64.png"),ImageFormat.Png);
            using(var large=Scale(b,8))large.Save(Path.Combine(root,"front-8x.png"),ImageFormat.Png);
            using(var before=new Bitmap(Path.Combine(root,"source","reference-detail-before.png")))
            using(var plate=new Bitmap(136,68,PixelFormat.Format32bppArgb)){
                for(int y=0;y<68;y++)for(int x=0;x<136;x++)plate.SetPixel(x,y,Color.FromArgb(42,46,52));
                Bitmap[] poses={before,b};for(int d=0;d<2;d++)for(int y=0;y<64;y++)for(int x=0;x<64;x++){
                    Color c=poses[d].GetPixel(x,y);if(c.A!=0)plate.SetPixel(2+d*68+x,2+y,c);
                }
                using(var large=Scale(plate,6))large.Save(Path.Combine(root,"reference-detail-comparison.png"),ImageFormat.Png);
            }
        }
        Console.WriteLine("Native64x64 front: manually authored wing folds and silhouettes; face, bow, baton and legs protected.");
    }
}
'@
[RestoreChickenFirstConceptV2]::Build($PSScriptRoot)
