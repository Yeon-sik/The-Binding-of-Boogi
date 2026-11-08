param()
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
$catDrawingReferences=@([System.Drawing.Bitmap].Assembly.Location,[System.Drawing.Color].Assembly.Location,[System.Console].Assembly.Location)
foreach($catDependency in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()) {
    $catDrawingReferences += [System.Reflection.Assembly]::Load($catDependency).Location
}
Add-Type -ReferencedAssemblies $catDrawingReferences -TypeDefinition @'
using System;
using System.IO;
using System.Drawing;
using System.Drawing.Imaging;
using System.Text;
public static class ZombieCatWalkV1 {
    const string Symbols="KNSHBFfbrRgmocEeVdlt";
    static readonly Color[] Palette={
        Color.FromArgb(10,15,30),Color.FromArgb(39,49,82),Color.FromArgb(64,77,118),
        Color.FromArgb(119,150,193),Color.FromArgb(167,187,215),Color.FromArgb(255,237,216),
        Color.FromArgb(220,193,171),Color.FromArgb(175,139,119),Color.FromArgb(165,60,81),
        Color.FromArgb(111,42,62),Color.FromArgb(139,137,150),Color.FromArgb(84,82,101),
        Color.FromArgb(127,134,92),Color.FromArgb(53,39,47),Color.FromArgb(47,72,57),
        Color.FromArgb(111,145,89),Color.FromArgb(188,205,131),Color.FromArgb(115,116,130),Color.FromArgb(164,164,174),Color.FromArgb(138,140,123)
    };
    static readonly Color Background=Color.FromArgb(24,28,43);
    static readonly int[] Durations={180,140,180,140};
    static Bitmap Canvas(int width,int height){return new Bitmap(width,height,PixelFormat.Format32bppArgb);}
    static Bitmap Read(string path){
        string[] rows=File.ReadAllLines(path);if(rows.Length!=64)throw new InvalidDataException("Expected 64 rows: "+path);
        var b=Canvas(64,64);
        for(int y=0;y<64;y++){
            if(rows[y].Length!=64)throw new InvalidDataException("Expected 64 columns: "+path);
            for(int x=0;x<64;x++)if(rows[y][x]!='.'){
                int index=Symbols.IndexOf(rows[y][x]);if(index<0)throw new InvalidDataException("Unknown palette symbol");
                b.SetPixel(x,y,Palette[index]);
            }
        }
        return b;
    }
    static void Validate(Bitmap b,string name){
        var seen=new bool[4096];var queue=new int[4096];int total=0,components=0;
        for(int y=0;y<64;y++)for(int x=0;x<64;x++){
            Color c=b.GetPixel(x,y);if(c.A==0)continue;total++;
            if(c.A!=255||Array.FindIndex(Palette,p=>p.ToArgb()==c.ToArgb())<0)throw new InvalidDataException(name+": invalid color/alpha");
            if(x<4||y<4||x>=60||y>=60)throw new InvalidDataException(name+": cropped edge / insufficient padding");
            if((b.GetPixel(x-1,y).A==0||b.GetPixel(x+1,y).A==0||b.GetPixel(x,y-1).A==0||b.GetPixel(x,y+1).A==0)&&c.ToArgb()!=Palette[0].ToArgb())throw new InvalidDataException(name+": open contour at "+x+","+y);
            if(seen[y*64+x])continue;components++;int head=0,tail=1;queue[0]=y*64+x;seen[y*64+x]=true;
            while(head<tail){int current=queue[head++],cx=current%64,cy=current/64;int[] xx={cx-1,cx+1,cx,cx},yy={cy,cy,cy-1,cy+1};for(int k=0;k<4;k++)if(xx[k]>=0&&xx[k]<64&&yy[k]>=0&&yy[k]<64){int n=yy[k]*64+xx[k];if(!seen[n]&&b.GetPixel(xx[k],yy[k]).A!=0){seen[n]=true;queue[tail++]=n;}}}
        }
        if(components!=1||total==0)throw new InvalidDataException(name+": detached pixels, components="+components);
    }
    static Bitmap Scale(Bitmap b,int scale){var result=Canvas(b.Width*scale,b.Height*scale);for(int y=0;y<result.Height;y++)for(int x=0;x<result.Width;x++)result.SetPixel(x,y,b.GetPixel(x/scale,y/scale));return result;}
    static void WriteCode(MemoryStream data,int code,ref int buffer,ref int bits){buffer|=code<<bits;bits+=6;while(bits>=8){data.WriteByte((byte)(buffer&255));buffer>>=8;bits-=8;}}
    static void Gif(Bitmap[] frames,string path,int scale=8){
        int width=frames[0].Width*scale,height=frames[0].Height*scale;
        using(var file=File.Create(path))using(var writer=new BinaryWriter(file)){
            writer.Write(Encoding.ASCII.GetBytes("GIF89a"));writer.Write((ushort)width);writer.Write((ushort)height);writer.Write(new byte[]{0xF4,0,0});
            for(int i=0;i<32;i++){Color c=i>0&&i<=Palette.Length?Palette[i-1]:Background;writer.Write(new byte[]{c.R,c.G,c.B});}
            writer.Write(new byte[]{0x21,0xFF,11});writer.Write(Encoding.ASCII.GetBytes("NETSCAPE2.0"));writer.Write(new byte[]{3,1,0,0,0});
            for(int f=0;f<frames.Length;f++){
                writer.Write(new byte[]{0x21,0xF9,4,4});writer.Write((ushort)(Durations[f]/10));writer.Write(new byte[]{0,0,0x2C});writer.Write((ushort)0);writer.Write((ushort)0);writer.Write((ushort)width);writer.Write((ushort)height);writer.Write((byte)0);writer.Write((byte)5);
                using(var packed=new MemoryStream()){
                    int buffer=0,bits=0,group=0;WriteCode(packed,32,ref buffer,ref bits);
                    for(int y=0;y<height;y++)for(int x=0;x<width;x++){
                        if(group==20){WriteCode(packed,32,ref buffer,ref bits);group=0;}
                        Color c=frames[f].GetPixel(x/scale,y/scale);int code=0;
                        if(c.A!=0){int index=Array.FindIndex(Palette,p=>p.ToArgb()==c.ToArgb());if(index<0)throw new InvalidDataException("GIF palette mismatch");code=index+1;}
                        WriteCode(packed,code,ref buffer,ref bits);group++;
                    }
                    WriteCode(packed,33,ref buffer,ref bits);if(bits>0)packed.WriteByte((byte)(buffer&255));byte[] data=packed.ToArray();
                    for(int i=0;i<data.Length;i+=255){int length=Math.Min(255,data.Length-i);writer.Write((byte)length);writer.Write(data,i,length);}writer.Write((byte)0);
                }
            }
            writer.Write((byte)0x3B);
        }
    }
    static void ExportFront(string root){
        var frames=new Bitmap[4];
        try{using(var sheet=Canvas(256,64)){
            for(int f=0;f<4;f++){
                frames[f]=Read(Path.Combine(root,"source","front-"+f+".grid.txt"));Validate(frames[f],"front-"+f);
                frames[f].Save(Path.Combine(root,"front-"+f+".png"),ImageFormat.Png);
                for(int y=0;y<64;y++)for(int x=0;x<64;x++)sheet.SetPixel(f*64+x,y,frames[f].GetPixel(x,y));
            }
            sheet.Save(Path.Combine(root,"walk-sheet.png"),ImageFormat.Png);
            using(var preview=Scale(sheet,8))preview.Save(Path.Combine(root,"walk-sheet-8x.png"),ImageFormat.Png);
            Gif(frames,Path.Combine(root,"walk-preview.gif"));
        }}finally{foreach(var frame in frames)if(frame!=null)frame.Dispose();}
        Console.WriteLine("Exported 4 native 64x64 front shuffle frames, 256x64 sheet and 512x512 loop.");
    }
    static void Place(Bitmap destination,Bitmap sprite,int ox,int oy){for(int y=0;y<sprite.Height;y++)for(int x=0;x<sprite.Width;x++)destination.SetPixel(ox+x,oy+y,sprite.GetPixel(x,y));}
    public static void Export(string root){
        ExportFront(root);
        string[] directions={"front","left","right","up"};
        var frames=new Bitmap[16];var preview=new Bitmap[4];
        try{using(var sheet=Canvas(256,256)){
            for(int f=0;f<4;f++)preview[f]=Canvas(144,144);
            for(int d=0;d<4;d++){
                var cycle=new Bitmap[4];
                for(int f=0;f<4;f++){
                    string name=directions[d]+"-"+f;var sprite=Read(Path.Combine(root,"source",name+".grid.txt"));frames[d*4+f]=sprite;cycle[f]=sprite;Validate(sprite,name);
                    if(d>0)sprite.Save(Path.Combine(root,name+".png"),ImageFormat.Png);
                    Place(sheet,sprite,f*64,d*64);Place(preview[f],sprite,4+(d%2)*72,4+(d/2)*72);
                }
                if(d>0){
                    Gif(cycle,Path.Combine(root,"walk-"+directions[d]+".gif"));
                    using(var idle=Read(Path.Combine(root,"source","idle-"+directions[d]+".grid.txt"))){Validate(idle,"idle-"+directions[d]);idle.Save(Path.Combine(root,"idle-"+directions[d]+".png"),ImageFormat.Png);}
                }
            }
            sheet.Save(Path.Combine(root,"walk-4dir-sheet.png"),ImageFormat.Png);
            using(var large=Scale(sheet,4))large.Save(Path.Combine(root,"walk-4dir-sheet-4x.png"),ImageFormat.Png);
            Gif(preview,Path.Combine(root,"walk-4dir-preview.gif"),4);
        }}finally{foreach(var frame in frames)if(frame!=null)frame.Dispose();foreach(var frame in preview)if(frame!=null)frame.Dispose();}
        Console.WriteLine("Exported 4 directions x 4 frames, 256x256 sheet and 576x576 overview loop.");
    }
}
'@
[ZombieCatWalkV1]::Export($PSScriptRoot)
