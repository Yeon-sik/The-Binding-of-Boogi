param([string[]]$References,[switch]$RebuildSources)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
$monsterReferences=@([System.Drawing.Bitmap].Assembly.Location,[System.Drawing.Color].Assembly.Location,[System.Console].Assembly.Location)
foreach($monsterDependency in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()) {
    $monsterReferences += [System.Reflection.Assembly]::Load($monsterDependency).Location
}
Add-Type -ReferencedAssemblies $monsterReferences -TypeDefinition @'
using System;
using System.IO;
using System.Drawing;
using System.Drawing.Imaging;

public static class BoogiFriendsFrontMonsters {
    static readonly Color[] P={
        Color.FromArgb(10,15,30),Color.FromArgb(39,49,82),Color.FromArgb(64,77,118),
        Color.FromArgb(119,150,193),Color.FromArgb(167,187,215),Color.FromArgb(255,237,216),
        Color.FromArgb(220,193,171),Color.FromArgb(175,139,119),Color.FromArgb(165,60,81),
        Color.FromArgb(111,42,62),Color.FromArgb(139,137,150),Color.FromArgb(84,82,101),
        Color.FromArgb(127,134,92),Color.FromArgb(53,39,47),
        Color.FromArgb(47,72,57),Color.FromArgb(111,145,89),Color.FromArgb(188,205,131),Color.FromArgb(115,116,130),Color.FromArgb(164,164,174),Color.FromArgb(138,140,123)
    };
    const string Symbols="KNSHBFfbrRgmocEeVdlt";
    static readonly string[] Names={"01-hansung-nyang","02-sangchi","03-white-chicken"};
    static readonly int[] MaxW={44,38,42},MaxH={52,36,52},Bottom={58,58,58};
    static Bitmap Canvas(int w=64,int h=64){return new Bitmap(w,h,PixelFormat.Format32bppArgb);}
    static int Nearest(Color c) {
        if(c.A<128)return -1;
        // Keep coral ears, backpack straps and combs red instead of classifying them as tan.
        if(c.R>95&&c.R>c.G*1.35&&c.R>c.B*1.3)return c.R<145?9:8;
        int best=0;long distance=long.MaxValue;
        for(int i=0;i<P.Length;i++) {
            long r=c.R-P[i].R,g=c.G-P[i].G,b=c.B-P[i].B,value=r*r+g*g+b*b;
            if(value<distance){best=i;distance=value;}
        }
        return best;
    }
    static Rectangle Bounds(Bitmap b) {
        int x0=b.Width,y0=b.Height,x1=-1,y1=-1;
        for(int y=0;y<b.Height;y++)for(int x=0;x<b.Width;x++)if(b.GetPixel(x,y).A>=128) {
            x0=Math.Min(x0,x);y0=Math.Min(y0,y);x1=Math.Max(x1,x);y1=Math.Max(y1,y);
        }
        if(x1<0)throw new InvalidDataException("Empty monster source");
        return new Rectangle(x0,y0,x1-x0+1,y1-y0+1);
    }
    static int Components(Bitmap b,int[] labels,int[] sizes) {
        for(int i=0;i<labels.Length;i++)labels[i]=-1;
        int count=0;var queue=new int[4096];
        for(int i=0;i<4096;i++) {
            if(labels[i]>=0||b.GetPixel(i%64,i/64).A==0)continue;
            int head=0,tail=1;queue[0]=i;labels[i]=count;
            while(head<tail) {
                int c=queue[head++],x=c%64,y=c/64;
                int[] xx={x-1,x+1,x,x},yy={y,y,y-1,y+1};
                for(int k=0;k<4;k++)if(xx[k]>=0&&xx[k]<64&&yy[k]>=0&&yy[k]<64) {
                    int n=yy[k]*64+xx[k];
                    if(labels[n]<0&&b.GetPixel(xx[k],yy[k]).A>0){labels[n]=count;queue[tail++]=n;}
                }
            }
            sizes[count++]=tail;
        }
        return count;
    }
    static void Clean(Bitmap b,string name) {
        var labels=new int[4096];var sizes=new int[4096];
        int count=Components(b,labels,sizes),removed=0,bridged=0;
        for(int i=0;i<4096;i++)if(labels[i]>=0&&sizes[labels[i]]<=2){b.SetPixel(i%64,i/64,Color.Transparent);removed++;}
        while((count=Components(b,labels,sizes))>1) {
            int join=-1;double best=double.MaxValue;
            for(int i=0;i<4096;i++)if(labels[i]>=0) {
                int x=i%64,y=i/64;
                for(int dy=-2;dy<=2;dy++)for(int dx=-2;dx<=2;dx++) {
                    if(Math.Abs(dx)+Math.Abs(dy)!=2)continue;
                    int xx=x+dx,yy=y+dy;
                    if(xx<0||xx>=64||yy<0||yy>=64)continue;
                    int other=labels[yy*64+xx];
                    if(other<0||other==labels[i])continue;
                    int mx=x+Math.Sign(dx),my=y+Math.Sign(dy);
                    if(dx!=0&&dy!=0) {
                        double a=(x-31.5)*(x-31.5)+(yy-32)*(yy-32);
                        double c=(xx-31.5)*(xx-31.5)+(y-32)*(y-32);
                        mx=a<c?x:xx;my=a<c?yy:y;
                    }
                    double score=(mx-31.5)*(mx-31.5)+(my-32)*(my-32);
                    if(b.GetPixel(mx,my).A==0&&score<best){best=score;join=my*64+mx;}
                }
            }
            if(join<0)throw new InvalidDataException(name+" contains a detached part requiring a native-grid edit");
            b.SetPixel(join%64,join/64,P[0]);bridged++;
        }
        using(var original=(Bitmap)b.Clone())for(int y=1;y<63;y++)for(int x=1;x<63;x++)if(original.GetPixel(x,y).A>0) {
            if(original.GetPixel(x-1,y).A==0||original.GetPixel(x+1,y).A==0||
               original.GetPixel(x,y-1).A==0||original.GetPixel(x,y+1).A==0)b.SetPixel(x,y,P[0]);
        }
        Console.WriteLine(name+": removed "+removed+" stray pixels; repaired "+bridged+" one-pixel joints");
    }
    static void RefineZombieFeatures(Bitmap b,int index) {
        if(index!=2)return;
        int[] xx={28,30,29,28,30},yy={17,17,18,19,19};
        for(int i=0;i<xx.Length;i++) {
            if(b.GetPixel(xx[i],yy[i]).A==0)throw new InvalidDataException("Bird face patch is outside its body");
            b.SetPixel(xx[i],yy[i],P[8]);
        }
        b.SetPixel(36,19,P[9]);
    }
    static Bitmap Import(string path,int index) {
        using(var source=new Bitmap(path)) {
            bool clearEdge=false;
            for(int x=0;x<source.Width;x++)if(source.GetPixel(x,0).A==0){clearEdge=true;break;}
            if(!clearEdge)throw new InvalidDataException("Reference needs a transparent background");
            Rectangle r=Bounds(source);
            double scale=Math.Min((double)MaxW[index]/r.Width,(double)MaxH[index]/r.Height);
            int w=Math.Max(1,(int)Math.Round(r.Width*scale)),h=Math.Max(1,(int)Math.Round(r.Height*scale));
            int ox=(64-w)/2,oy=Bottom[index]+1-h;
            var b=Canvas();
            for(int y=0;y<h;y++)for(int x=0;x<w;x++) {
                var votes=new int[P.Length+1];
                for(int sy=0;sy<5;sy++)for(int sx=0;sx<5;sx++) {
                    int xx=r.X+Math.Min(r.Width-1,(int)((x+(sx+.5)/5)*r.Width/w));
                    int yy=r.Y+Math.Min(r.Height-1,(int)((y+(sy+.5)/5)*r.Height/h));
                    votes[Nearest(source.GetPixel(xx,yy))+1]++;
                }
                int winner=0;
                for(int k=1;k<votes.Length;k++)if(votes[k]>votes[winner])winner=k;
                if(winner>0)b.SetPixel(ox+x,oy+y,P[winner-1]);
            }
            Clean(b,Names[index]);RefineZombieFeatures(b,index);return b;
        }
    }
    static void Grid(Bitmap b,string path) {
        var rows=new string[64];
        for(int y=0;y<64;y++) {
            var row=new char[64];
            for(int x=0;x<64;x++) {
                Color c=b.GetPixel(x,y);row[x]='.';
                if(c.A>0) {
                    int n=Array.FindIndex(P,p=>p.ToArgb()==c.ToArgb());
                    if(n<0)throw new InvalidDataException("Unexpected palette color");
                    row[x]=Symbols[n];
                }
            }
            rows[y]=new string(row);
        }
        File.WriteAllLines(path,rows);
    }
    static Bitmap Read(string path) {
        string[] rows=File.ReadAllLines(path);
        if(rows.Length!=64)throw new InvalidDataException("Expected 64 grid rows");
        var b=Canvas();
        for(int y=0;y<64;y++) {
            if(rows[y].Length!=64)throw new InvalidDataException("Expected 64 columns");
            for(int x=0;x<64;x++)if(rows[y][x]!='.') {
                int n=Symbols.IndexOf(rows[y][x]);
                if(n<0)throw new InvalidDataException("Unknown grid symbol");
                b.SetPixel(x,y,P[n]);
            }
        }
        return b;
    }
    static void Validate(Bitmap b,string name) {
        var labels=new int[4096];var sizes=new int[4096];
        if(Components(b,labels,sizes)!=1)throw new InvalidDataException(name+" has detached pixels");
        Rectangle r=Bounds(b);
        if(r.Left<4||r.Top<4||r.Right>60||r.Bottom>60)throw new InvalidDataException(name+" needs canvas padding");
        for(int y=0;y<64;y++)for(int x=0;x<64;x++) {
            Color c=b.GetPixel(x,y);
            if(c.A!=0&&c.A!=255)throw new InvalidDataException("Partial alpha");
            if(c.A==0)continue;
            if(Array.FindIndex(P,p=>p.ToArgb()==c.ToArgb())<0)throw new InvalidDataException("Unexpected color");
            if((b.GetPixel(x-1,y).A==0||b.GetPixel(x+1,y).A==0||b.GetPixel(x,y-1).A==0||b.GetPixel(x,y+1).A==0)
               &&c.ToArgb()!=P[0].ToArgb())throw new InvalidDataException(name+" has an open exterior contour");
        }
    }
    public static void Export(string root,string[] references,bool rebuild) {
        Directory.CreateDirectory(Path.Combine(root,"source"));
        var sheet=Canvas(192,64);
        for(int i=0;i<Names.Length;i++) {
            string grid=Path.Combine(root,"source",Names[i]+".grid.txt");
            if(!File.Exists(grid)||rebuild) {
                if(references==null||references.Length!=3)throw new InvalidDataException("Supply three reference paths only when importing sources");
                using(var imported=Import(references[i],i))Grid(imported,grid);
            }
            using(var sprite=Read(grid)) {
                Validate(sprite,Names[i]);
                sprite.Save(Path.Combine(root,Names[i]+".png"),ImageFormat.Png);
                for(int y=0;y<64;y++)for(int x=0;x<64;x++)sheet.SetPixel(i*64+x,y,sprite.GetPixel(x,y));
            }
        }
        sheet.Save(Path.Combine(root,"front-sheet.png"),ImageFormat.Png);
        using(var preview=Canvas(1536,512)) {
            for(int y=0;y<512;y++)for(int x=0;x<1536;x++)preview.SetPixel(x,y,sheet.GetPixel(x/8,y/8));
            preview.Save(Path.Combine(root,"front-sheet-8x.png"),ImageFormat.Png);
        }
        sheet.Dispose();
    }
}
'@
if($RebuildSources -and $References.Count -ne 3) { throw 'RebuildSources requires three reference image paths' }
[BoogiFriendsFrontMonsters]::Export($PSScriptRoot,$References,$RebuildSources.IsPresent)
