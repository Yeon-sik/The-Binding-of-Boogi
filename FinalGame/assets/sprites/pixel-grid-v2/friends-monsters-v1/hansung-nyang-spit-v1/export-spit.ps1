param()
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
$catSpitReferences=@([System.Drawing.Bitmap].Assembly.Location,[System.Drawing.Color].Assembly.Location,[System.Console].Assembly.Location)
foreach($catSpitDependency in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()) {$catSpitReferences += [System.Reflection.Assembly]::Load($catSpitDependency).Location}
Add-Type -ReferencedAssemblies $catSpitReferences -TypeDefinition @'
using System;
using System.IO;
using System.Drawing;
using System.Drawing.Imaging;
using System.Text;
public static class ZombieCatSpitV1 {
    const string Symbols="KNSHBFfbrRgmocEeVdlt";
    static readonly Color[] Palette={Color.FromArgb(10,15,30),Color.FromArgb(39,49,82),Color.FromArgb(64,77,118),Color.FromArgb(119,150,193),Color.FromArgb(167,187,215),Color.FromArgb(255,237,216),Color.FromArgb(220,193,171),Color.FromArgb(175,139,119),Color.FromArgb(165,60,81),Color.FromArgb(111,42,62),Color.FromArgb(139,137,150),Color.FromArgb(84,82,101),Color.FromArgb(127,134,92),Color.FromArgb(53,39,47),Color.FromArgb(47,72,57),Color.FromArgb(111,145,89),Color.FromArgb(188,205,131),Color.FromArgb(115,116,130),Color.FromArgb(164,164,174),Color.FromArgb(138,140,123)};
    static readonly Color Background=Color.FromArgb(24,28,43);
    static readonly string[] Directions={"front","left","right","up"};
    static readonly int[] PreviewDurations={160,200,120,600};
    static readonly int[,] Muzzles={{32,37},{18,36},{47,36},{32,13}};
    static readonly int[,] Vectors={{0,1},{-1,0},{1,0},{0,-1}};
    static Bitmap Canvas(int width,int height){return new Bitmap(width,height,PixelFormat.Format32bppArgb);}
    static Bitmap Read(string path,int size){var rows=File.ReadAllLines(path);if(rows.Length!=size)throw new InvalidDataException("Wrong grid height: "+path);var b=Canvas(size,size);for(int y=0;y<size;y++){if(rows[y].Length!=size)throw new InvalidDataException("Wrong grid width: "+path);for(int x=0;x<size;x++)if(rows[y][x]!='.'){int i=Symbols.IndexOf(rows[y][x]);if(i<0)throw new InvalidDataException("Unknown palette symbol");b.SetPixel(x,y,Palette[i]);}}return b;}
    static void Validate(Bitmap b,string name,int padding){var seen=new bool[b.Width*b.Height];var queue=new int[seen.Length];int count=0,total=0;
        for(int y=0;y<b.Height;y++)for(int x=0;x<b.Width;x++){var c=b.GetPixel(x,y);if(c.A==0)continue;total++;if(c.A!=255||Array.FindIndex(Palette,p=>p.ToArgb()==c.ToArgb())<0)throw new InvalidDataException(name+": invalid alpha/palette");if(x<padding||y<padding||x>=b.Width-padding||y>=b.Height-padding)throw new InvalidDataException(name+": cropped edge");if((b.GetPixel(x-1,y).A==0||b.GetPixel(x+1,y).A==0||b.GetPixel(x,y-1).A==0||b.GetPixel(x,y+1).A==0)&&c.ToArgb()!=Palette[0].ToArgb())throw new InvalidDataException(name+": open contour at "+x+","+y);
            int start=y*b.Width+x;if(seen[start])continue;count++;int head=0,tail=1;queue[0]=start;seen[start]=true;while(head<tail){int q=queue[head++],cx=q%b.Width,cy=q/b.Width;int[] xx={cx-1,cx+1,cx,cx},yy={cy,cy,cy-1,cy+1};for(int k=0;k<4;k++)if(xx[k]>=0&&xx[k]<b.Width&&yy[k]>=0&&yy[k]<b.Height){int n=yy[k]*b.Width+xx[k];if(!seen[n]&&b.GetPixel(xx[k],yy[k]).A!=0){seen[n]=true;queue[tail++]=n;}}}
        }
        if(count!=1||total==0)throw new InvalidDataException(name+": detached pixels, components="+count);
    }
    static void Place(Bitmap destination,Bitmap sprite,int ox,int oy){for(int y=0;y<sprite.Height;y++)for(int x=0;x<sprite.Width;x++){var c=sprite.GetPixel(x,y);if(c.A==0)continue;if(ox+x<0||ox+x>=destination.Width||oy+y<0||oy+y>=destination.Height)throw new InvalidDataException("Preview cropped an opaque pixel");destination.SetPixel(ox+x,oy+y,c);}}
    static Bitmap Scale(Bitmap b,int scale){var r=Canvas(b.Width*scale,b.Height*scale);for(int y=0;y<r.Height;y++)for(int x=0;x<r.Width;x++)r.SetPixel(x,y,b.GetPixel(x/scale,y/scale));return r;}
    static void WriteCode(MemoryStream data,int code,ref int buffer,ref int bits){buffer|=code<<bits;bits+=6;while(bits>=8){data.WriteByte((byte)(buffer&255));buffer>>=8;bits-=8;}}
    static void Gif(Bitmap[] frames,string path,int scale){int width=frames[0].Width*scale,height=frames[0].Height*scale;
        using(var file=File.Create(path))using(var writer=new BinaryWriter(file)){writer.Write(Encoding.ASCII.GetBytes("GIF89a"));writer.Write((ushort)width);writer.Write((ushort)height);writer.Write(new byte[]{0xF4,0,0});for(int i=0;i<32;i++){var c=i>0&&i<=Palette.Length?Palette[i-1]:Background;writer.Write(new byte[]{c.R,c.G,c.B});}writer.Write(new byte[]{0x21,0xFF,11});writer.Write(Encoding.ASCII.GetBytes("NETSCAPE2.0"));writer.Write(new byte[]{3,1,0,0,0});
            for(int f=0;f<frames.Length;f++){writer.Write(new byte[]{0x21,0xF9,4,4});writer.Write((ushort)(PreviewDurations[f]/10));writer.Write(new byte[]{0,0,0x2C});writer.Write((ushort)0);writer.Write((ushort)0);writer.Write((ushort)width);writer.Write((ushort)height);writer.Write((byte)0);writer.Write((byte)5);
                using(var packed=new MemoryStream()){int buffer=0,bits=0,group=0;WriteCode(packed,32,ref buffer,ref bits);for(int y=0;y<height;y++)for(int x=0;x<width;x++){if(group==20){WriteCode(packed,32,ref buffer,ref bits);group=0;}var c=frames[f].GetPixel(x/scale,y/scale);int code=0;if(c.A!=0){int index=Array.FindIndex(Palette,p=>p.ToArgb()==c.ToArgb());if(index<0)throw new InvalidDataException("Preview color outside palette");code=index+1;}WriteCode(packed,code,ref buffer,ref bits);group++;}WriteCode(packed,33,ref buffer,ref bits);if(bits>0)packed.WriteByte((byte)(buffer&255));var data=packed.ToArray();for(int i=0;i<data.Length;i+=255){int length=Math.Min(255,data.Length-i);writer.Write((byte)length);writer.Write(data,i,length);}writer.Write((byte)0);}
            }writer.Write((byte)0x3B);
        }
    }
    static Bitmap Scene(Bitmap body,Bitmap blob,int direction,int frame){var scene=Canvas(96,96);int distance=frame==2?8:22;int bx=16+Muzzles[direction,0]+Vectors[direction,0]*distance-8,by=16+Muzzles[direction,1]+Vectors[direction,1]*distance-8;bool active=frame>=2;if(active&&direction==3)Place(scene,blob,bx,by);Place(scene,body,16,16);if(active&&direction!=3)Place(scene,blob,bx,by);return scene;}
    public static void Export(string root){var frames=new Bitmap[16];var blobs=new Bitmap[4];var overview=new Bitmap[4];
        try{using(var sheet=Canvas(256,256))using(var projectileSheet=Canvas(64,16)){
            for(int f=0;f<4;f++)overview[f]=Canvas(200,200);
            for(int d=0;d<4;d++){blobs[d]=Read(Path.Combine(root,"source","spit-"+Directions[d]+".grid.txt"),16);Validate(blobs[d],"spit-"+Directions[d],2);blobs[d].Save(Path.Combine(root,"spit-"+Directions[d]+".png"),ImageFormat.Png);Place(projectileSheet,blobs[d],d*16,0);var scenes=new Bitmap[4];
                try{for(int f=0;f<4;f++){string name=Directions[d]+"-"+f;frames[d*4+f]=Read(Path.Combine(root,"source",name+".grid.txt"),64);Validate(frames[d*4+f],name,4);frames[d*4+f].Save(Path.Combine(root,name+".png"),ImageFormat.Png);Place(sheet,frames[d*4+f],f*64,d*64);scenes[f]=Scene(frames[d*4+f],blobs[d],d,f);Place(overview[f],scenes[f],4+(d%2)*96,4+(d/2)*96);}Gif(scenes,Path.Combine(root,"attack-"+Directions[d]+".gif"),6);}finally{foreach(var scene in scenes)if(scene!=null)scene.Dispose();}
            }
            sheet.Save(Path.Combine(root,"attack-sheet.png"),ImageFormat.Png);projectileSheet.Save(Path.Combine(root,"spit-projectiles.png"),ImageFormat.Png);using(var large=Scale(sheet,4))large.Save(Path.Combine(root,"attack-sheet-4x.png"),ImageFormat.Png);using(var large=Scale(projectileSheet,8))large.Save(Path.Combine(root,"spit-projectiles-8x.png"),ImageFormat.Png);using(var release=Scale(overview[2],3))release.Save(Path.Combine(root,"attack-release-preview.png"),ImageFormat.Png);Gif(overview,Path.Combine(root,"attack-preview.gif"),3);
        }}finally{foreach(var b in frames)if(b!=null)b.Dispose();foreach(var b in blobs)if(b!=null)b.Dispose();foreach(var b in overview)if(b!=null)b.Dispose();}
        Console.WriteLine("Exported 16 mouth-spit frames, 4 separate 16x16 projectiles and attack previews.");
    }
}
'@
[ZombieCatSpitV1]::Export($PSScriptRoot)
