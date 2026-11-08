param()
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
$nyangPreviewRefs=@([System.Drawing.Bitmap].Assembly.Location,[System.Drawing.Color].Assembly.Location,[System.Console].Assembly.Location)
foreach($nyangPreviewDependency in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()){$nyangPreviewRefs += [System.Reflection.Assembly]::Load($nyangPreviewDependency).Location}
Add-Type -ReferencedAssemblies $nyangPreviewRefs -TypeDefinition @'
using System;
using System.IO;
using System.Drawing;
using System.Drawing.Imaging;
public static class ExportNyangDetailPreviewV1 {
    const string Symbols="KNSHBFfbrRgmocEeVdlt";
    static readonly Color[] Palette={Color.FromArgb(10,15,30),Color.FromArgb(39,49,82),Color.FromArgb(64,77,118),Color.FromArgb(119,150,193),Color.FromArgb(167,187,215),Color.FromArgb(255,237,216),Color.FromArgb(220,193,171),Color.FromArgb(175,139,119),Color.FromArgb(165,60,81),Color.FromArgb(111,42,62),Color.FromArgb(139,137,150),Color.FromArgb(84,82,101),Color.FromArgb(127,134,92),Color.FromArgb(53,39,47),Color.FromArgb(47,72,57),Color.FromArgb(111,145,89),Color.FromArgb(188,205,131),Color.FromArgb(115,116,130),Color.FromArgb(164,164,174),Color.FromArgb(138,140,123)};
    static Bitmap Read(string path){var a=File.ReadAllLines(path);var b=new Bitmap(64,64,PixelFormat.Format32bppArgb);for(int y=0;y<64;y++)for(int x=0;x<64;x++)if(a[y][x]!='.')b.SetPixel(x,y,Palette[Symbols.IndexOf(a[y][x])]);return b;}
    static Bitmap Scale(Bitmap b,int s){var r=new Bitmap(b.Width*s,b.Height*s,PixelFormat.Format32bppArgb);for(int y=0;y<r.Height;y++)for(int x=0;x<r.Width;x++)r.SetPixel(x,y,b.GetPixel(x/s,y/s));return r;}
    public static void Export(string source){string root=Path.GetFullPath(Path.Combine(source,"..",".."));
        using(var before=new Bitmap(Path.Combine(source,"natural-before.png")))
        using(var after=Read(Path.Combine(root,"source","01-hansung-nyang.grid.txt"))){
            using(var enlarged=Scale(after,8))enlarged.Save(Path.Combine(root,"01-hansung-nyang-8x.png"),ImageFormat.Png);
            using(var plate=new Bitmap(136,68,PixelFormat.Format32bppArgb)){
                for(int y=0;y<68;y++)for(int x=0;x<136;x++)plate.SetPixel(x,y,Color.FromArgb(42,46,52));
                for(int column=0;column<2;column++){
                    Bitmap pose=column==0?before:after;
                    for(int y=0;y<64;y++)for(int x=0;x<64;x++){var c=pose.GetPixel(x,y);if(c.A!=0)plate.SetPixel(2+column*68+x,2+y,c);}
                }
                using(var enlarged=Scale(plate,6))enlarged.Save(Path.Combine(root,"01-hansung-nyang-detail-comparison.png"),ImageFormat.Png);
            }
        }
        using(var views=new Bitmap(136,136,PixelFormat.Format32bppArgb)){
            for(int y=0;y<136;y++)for(int x=0;x<136;x++)views.SetPixel(x,y,Color.FromArgb(42,46,52));
            string[] dirs={"front","left","right","up"};
            for(int d=0;d<4;d++){
                string path=d==0?Path.Combine(root,"source","01-hansung-nyang.grid.txt"):Path.Combine(root,"hansung-nyang-walk-v1","source","idle-"+dirs[d]+".grid.txt");
                using(var pose=Read(path))for(int y=0;y<64;y++)for(int x=0;x<64;x++){var c=pose.GetPixel(x,y);if(c.A!=0)views.SetPixel(2+(d%2)*68+x,2+(d/2)*68+y,c);}
            }
            using(var enlarged=Scale(views,4))enlarged.Save(Path.Combine(root,"01-hansung-nyang-4dir-preview.png"),ImageFormat.Png);
        }
        using(var beforeFront=Read(Path.Combine(source,"body-before","front.grid.txt")))
        using(var beforeRight=Read(Path.Combine(source,"body-before","right.grid.txt")))
        using(var afterFront=Read(Path.Combine(root,"source","01-hansung-nyang.grid.txt")))
        using(var afterRight=Read(Path.Combine(root,"hansung-nyang-walk-v1","source","idle-right.grid.txt")))
        using(var plate=new Bitmap(136,136,PixelFormat.Format32bppArgb)){
            for(int y=0;y<136;y++)for(int x=0;x<136;x++)plate.SetPixel(x,y,Color.FromArgb(42,46,52));
            Bitmap[] poses={beforeFront,afterFront,beforeRight,afterRight};
            for(int d=0;d<4;d++)for(int y=0;y<64;y++)for(int x=0;x<64;x++){
                Color c=poses[d].GetPixel(x,y);if(c.A!=0)plate.SetPixel(2+d%2*68+x,2+d/2*68+y,c);
            }
            using(var enlarged=Scale(plate,4))enlarged.Save(Path.Combine(root,"01-hansung-nyang-body-comparison.png"),ImageFormat.Png);
        }
        using(var before=Read(Path.Combine(source,"body-before","front-wide.grid.txt")))
        using(var after=Read(Path.Combine(root,"source","01-hansung-nyang.grid.txt")))
        using(var plate=new Bitmap(136,68,PixelFormat.Format32bppArgb)){
            for(int y=0;y<68;y++)for(int x=0;x<136;x++)plate.SetPixel(x,y,Color.FromArgb(42,46,52));
            Bitmap[] poses={before,after};for(int d=0;d<2;d++)for(int y=0;y<64;y++)for(int x=0;x<64;x++){
                Color c=poses[d].GetPixel(x,y);if(c.A!=0)plate.SetPixel(2+d*68+x,2+y,c);
            }
            using(var enlarged=Scale(plate,4))enlarged.Save(Path.Combine(root,"01-hansung-nyang-front-arms-comparison.png"),ImageFormat.Png);
        }
    }
}
'@
[ExportNyangDetailPreviewV1]::Export($PSScriptRoot)
