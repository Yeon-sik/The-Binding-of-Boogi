param()
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
$sangchiDrawingReferences=@([System.Drawing.Bitmap].Assembly.Location,[System.Drawing.Color].Assembly.Location,[System.Console].Assembly.Location)
foreach($sangchiDependency in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()) {
    $sangchiDrawingReferences += [System.Reflection.Assembly]::Load($sangchiDependency).Location
}
Add-Type -ReferencedAssemblies $sangchiDrawingReferences -TypeDefinition @'
using System;
using System.IO;
using System.Drawing;
using System.Drawing.Imaging;
using System.Text;
public static class QuadrupedSangchiRunV5 {
    const string Symbols="KNSHBFfbrRgmocEeV";
    static readonly Color[] Palette={
        Color.FromArgb(10,15,30),Color.FromArgb(39,49,82),Color.FromArgb(64,77,118),
        Color.FromArgb(119,150,193),Color.FromArgb(167,187,215),Color.FromArgb(255,237,216),
        Color.FromArgb(220,193,171),Color.FromArgb(175,139,119),Color.FromArgb(165,60,81),
        Color.FromArgb(111,42,62),Color.FromArgb(139,137,150),Color.FromArgb(84,82,101),
        Color.FromArgb(127,134,92),Color.FromArgb(53,39,47),Color.FromArgb(47,72,57),
        Color.FromArgb(111,145,89),Color.FromArgb(188,205,131)
    };
    static readonly Color Background=Color.FromArgb(24,28,43);
    static readonly int[] Durations={90,70,90,70};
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
    static void Place(Bitmap destination,Bitmap sprite,int ox,int oy){for(int y=0;y<sprite.Height;y++)for(int x=0;x<sprite.Width;x++)destination.SetPixel(ox+x,oy+y,sprite.GetPixel(x,y));}
    public static void Export(string root){
        string[] directions={"front","left","right","up"};var frames=new Bitmap[16];var preview=new Bitmap[4];
        try{using(var sheet=Canvas(256,256)){
            for(int f=0;f<4;f++)preview[f]=Canvas(144,144);
            for(int d=0;d<4;d++){
                var cycle=new Bitmap[4];
                using(var idle=Read(Path.Combine(root,"source","idle-"+directions[d]+".grid.txt"))){Validate(idle,"idle-"+directions[d]);idle.Save(Path.Combine(root,"idle-"+directions[d]+".png"),ImageFormat.Png);}
                for(int f=0;f<4;f++){
                    string name="run-"+directions[d]+"-"+f;var sprite=Read(Path.Combine(root,"source",name+".grid.txt"));frames[d*4+f]=sprite;cycle[f]=sprite;Validate(sprite,name);
                    sprite.Save(Path.Combine(root,name+".png"),ImageFormat.Png);Place(sheet,sprite,f*64,d*64);Place(preview[f],sprite,4+(d%2)*72,4+(d/2)*72);
                }
                Gif(cycle,Path.Combine(root,"run-"+directions[d]+".gif"));
                if(d==0){var closeups=new Bitmap[4];try{for(int f=0;f<4;f++){for(int y=0;y<34;y++)for(int x=0;x<64;x++)if(cycle[f].GetPixel(x,y).A!=0)throw new InvalidDataException("Front closeup would clip a pixel");closeups[f]=cycle[f].Clone(new Rectangle(0,34,64,26),PixelFormat.Format32bppArgb);}Gif(closeups,Path.Combine(root,"run-front-preview.gif"));}finally{foreach(var closeup in closeups)if(closeup!=null)closeup.Dispose();}}
                if(d==2){var closeups=new Bitmap[4];try{for(int f=0;f<4;f++){for(int y=0;y<34;y++)for(int x=0;x<64;x++)if(cycle[f].GetPixel(x,y).A!=0)throw new InvalidDataException("Side closeup would clip a pixel");closeups[f]=cycle[f].Clone(new Rectangle(0,34,64,26),PixelFormat.Format32bppArgb);}Gif(closeups,Path.Combine(root,"run-side-preview.gif"));}finally{foreach(var closeup in closeups)if(closeup!=null)closeup.Dispose();}}
            }
            sheet.Save(Path.Combine(root,"run-sheet.png"),ImageFormat.Png);
            using(var large=Scale(sheet,4))large.Save(Path.Combine(root,"run-sheet-4x.png"),ImageFormat.Png);
            Gif(preview,Path.Combine(root,"run-preview.gif"),4);
            // A neutral-background comparison makes dark contour changes readable.
            using(var before=Read(Path.Combine(root,"..","sangchi-run-v4","source","run-right-1.grid.txt")))
            using(var plate=Canvas(118,40)){
                for(int y=0;y<40;y++)for(int x=0;x<118;x++)plate.SetPixel(x,y,Color.FromArgb(42,46,52));
                for(int column=0;column<2;column++){
                    Bitmap pose=column==0?before:frames[9];
                    for(int y=0;y<36;y++)for(int x=0;x<56;x++){
                        Color pixel=pose.GetPixel(4+x,24+y);
                        if(pixel.A!=0)plate.SetPixel(2+column*58+x,2+y,pixel);
                    }
                }
                using(var enlarged=Scale(plate,8))enlarged.Save(Path.Combine(root,"detail-comparison.png"),ImageFormat.Png);
            }
        }}finally{foreach(var frame in frames)if(frame!=null)frame.Dispose();foreach(var frame in preview)if(frame!=null)frame.Dispose();}
        Console.WriteLine("Exported Sangchi movement only: 4 directions x 4 native 64x64 frames, 320ms quadruped cycle.");
    }
}
'@
[QuadrupedSangchiRunV5]::Export($PSScriptRoot)
