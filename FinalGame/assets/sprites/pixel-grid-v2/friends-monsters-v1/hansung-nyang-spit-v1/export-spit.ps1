param()
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
$catSpitAtlas = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'atlas.json') -Raw | ConvertFrom-Json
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
    static readonly int[] PreviewDurations={160,200,120,600};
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
    static Bitmap Scene(Bitmap body,Bitmap blob,int[] muzzle,int frame,bool upward){
        const int bodyOffset=16;
        var scene=Canvas(96,96);
        int distance=(frame==2?8:22)*(upward?-1:1);
        int x=bodyOffset+muzzle[0]-blob.Width/2;
        int y=bodyOffset+muzzle[1]+distance-blob.Height/2;
        if(frame>=2&&upward)Place(scene,blob,x,y);
        Place(scene,body,bodyOffset,bodyOffset);
        if(frame>=2&&!upward)Place(scene,blob,x,y);
        return scene;
    }

    static void ExportDirection(string root,string direction,int row,Bitmap sheet,Bitmap[] overview,Bitmap blob,int[] muzzle){
        var scenes=new Bitmap[4];
        try{
            for(int f=0;f<scenes.Length;f++){
                string name=direction+"-"+f;
                using(var sprite=Read(Path.Combine(root,"source",name+".grid.txt"),64)){
                    Validate(sprite,name,4);
                    sprite.Save(Path.Combine(root,name+".png"),ImageFormat.Png);
                    Place(sheet,sprite,f*64,row*64);
                    scenes[f]=Scene(sprite,blob,muzzle,f,direction=="up");
                    Place(overview[f],scenes[f],4+(row%2)*96,4+(row/2)*96);
                }
            }
            Gif(scenes,Path.Combine(root,"attack-"+direction+".gif"),6);
        }finally{
            foreach(var scene in scenes)if(scene!=null)scene.Dispose();
        }
    }

    static void ExportFlight(string root){
        string[] directions={"front","up"};
        using(var sheet=Canvas(48,32)){
            for(int row=0;row<directions.Length;row++){
                for(int frame=0;frame<3;frame++){
                    string name="spit-"+directions[row]+"-"+frame;
                    using(var sprite=Read(Path.Combine(root,"source",name+".grid.txt"),16)){
                        Validate(sprite,name,2);
                        Place(sheet,sprite,frame*16,row*16);
                    }
                }
            }
            sheet.Save(Path.Combine(root,"spit-flight-sheet.png"),ImageFormat.Png);
            using(var preview=Scale(sheet,8)){
                preview.Save(Path.Combine(root,"spit-flight-sheet-8x.png"),ImageFormat.Png);
            }
        }
    }

    public static void Export(string root,string[] directions,int[] frontMuzzle,int[] upMuzzle){
        var overview=new Bitmap[4];
        try{
            using(var sheet=Canvas(256,64*directions.Length))
            using(var projectiles=Canvas(32,16))
            using(var frontBlob=Read(Path.Combine(root,"source","spit-front.grid.txt"),16))
            using(var upBlob=Read(Path.Combine(root,"source","spit-up.grid.txt"),16)){
                Validate(frontBlob,"spit-front",2);
                Validate(upBlob,"spit-up",2);
                frontBlob.Save(Path.Combine(root,"spit-front.png"),ImageFormat.Png);
                upBlob.Save(Path.Combine(root,"spit-up.png"),ImageFormat.Png);
                Place(projectiles,frontBlob,0,0);
                Place(projectiles,upBlob,16,0);
                for(int f=0;f<overview.Length;f++)
                    overview[f]=Canvas(200,8+96*((directions.Length+1)/2));
                for(int row=0;row<directions.Length;row++){
                    bool upward=directions[row]=="up";
                    ExportDirection(root,directions[row],row,sheet,overview,upward?upBlob:frontBlob,upward?upMuzzle:frontMuzzle);
                }
                sheet.Save(Path.Combine(root,"attack-sheet.png"),ImageFormat.Png);
                projectiles.Save(Path.Combine(root,"spit-projectiles.png"),ImageFormat.Png);
                using(var large=Scale(sheet,4))large.Save(Path.Combine(root,"attack-sheet-4x.png"),ImageFormat.Png);
                using(var large=Scale(projectiles,8))large.Save(Path.Combine(root,"spit-projectiles-8x.png"),ImageFormat.Png);
                using(var release=Scale(overview[2],3))release.Save(Path.Combine(root,"attack-release-preview.png"),ImageFormat.Png);
                Gif(overview,Path.Combine(root,"attack-preview.gif"),3);
            }
        }finally{
            foreach(var scene in overview)if(scene!=null)scene.Dispose();
        }
        ExportFlight(root);
        Console.WriteLine("Exported four motion rows, front and upward projectiles, and native-pixel previews.");
    }
}
'@
$front = $catSpitAtlas.animations | Where-Object direction -eq 'front'
$up = $catSpitAtlas.animations | Where-Object direction -eq 'up'
[ZombieCatSpitV1]::Export($PSScriptRoot, [string[]]$catSpitAtlas.animations.direction, [int[]]$front.muzzle, [int[]]$up.muzzle)
