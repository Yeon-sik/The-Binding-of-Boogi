param([switch]$RebuildSources,[switch]$DetailedPreviews)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$attackReferences = @([System.Drawing.Bitmap].Assembly.Location, [System.Drawing.Color].Assembly.Location, [System.Console].Assembly.Location)
foreach ($attackDependency in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()) {
    $attackReferences += [System.Reflection.Assembly]::Load($attackDependency).Location
}
Add-Type -ReferencedAssemblies $attackReferences -TypeDefinition @'
using System;
using System.IO;
using System.Drawing;
using System.Drawing.Imaging;

public static class BoogiAttackV1 {
    static readonly Color[] P = {
        Color.FromArgb(10,15,30),Color.FromArgb(39,49,82),Color.FromArgb(64,77,118),Color.FromArgb(119,150,193),
        Color.FromArgb(167,187,215),Color.FromArgb(255,237,216),Color.FromArgb(220,193,171),Color.FromArgb(175,139,119),
        Color.FromArgb(165,60,81),Color.FromArgb(111,42,62),Color.FromArgb(139,137,150),Color.FromArgb(84,82,101),
        Color.FromArgb(127,134,92),Color.FromArgb(53,39,47)
    };
    static readonly Color BG = Color.FromArgb(24,28,43);
    const string Symbols = "KNSHBFfbrRgmoc";
    static readonly string[] Dirs = {"down","left","right","up"};
    static readonly string[] Phases = {"idle","windup","swing","release","follow","recover"};
    static readonly Point[] Anchors = {new Point(42,44),new Point(34,40),new Point(30,40),new Point(21,39)};
    static readonly Point[] Muzzles = {new Point(44,60),new Point(16,46),new Point(48,46),new Point(13,25)};
    static readonly Point[][] HandPoses={new[]{Pt(38,49),Pt(42,54),Pt(44,56),Pt(45,57),Pt(44,53)},new[]{Pt(31,45),Pt(26,43),Pt(21,46),Pt(26,49),Pt(38,49)},new[]{Pt(33,45),Pt(38,43),Pt(43,46),Pt(38,49),Pt(29,49)},new[]{Pt(15,38),Pt(13,33),Pt(13,29),Pt(14,31),Pt(18,47)}};
    public static Point HandAt(int direction,int phase) {
        Point[] idle={Pt(44,52),Pt(38,49),Pt(28,48),Pt(18,47)};
        return phase==0?idle[direction]:HandPoses[direction][phase-1];
    }
    static Bitmap Canvas(int w=64,int h=64) { return new Bitmap(w,h,PixelFormat.Format32bppArgb); }
    static void Save(Bitmap b,string p) { b.Save(p,ImageFormat.Png); }
    static void Place(Bitmap dest,Bitmap src,int ox,int oy) {
        for(int y=0;y<src.Height;y++)for(int x=0;x<src.Width;x++) {
            Color c=src.GetPixel(x,y);int xx=x+ox,yy=y+oy;
            if(c.A==255&&xx>=0&&yy>=0&&xx<dest.Width&&yy<dest.Height)dest.SetPixel(xx,yy,c);
        }
    }
    static Bitmap Scale(Bitmap b,int s) {
        var result=Canvas(b.Width*s,b.Height*s);
        for(int y=0;y<result.Height;y++)for(int x=0;x<result.Width;x++)result.SetPixel(x,y,b.GetPixel(x/s,y/s));
        return result;
    }
    static void Grid(Bitmap b,string path) {
        var rows=new string[64];
        for(int y=0;y<64;y++) {
            var line=new char[64];
            for(int x=0;x<64;x++) {
                Color c=b.GetPixel(x,y);line[x]='.';
                if(c.A==0)continue;
                int k=Array.FindIndex(P,p=>p.ToArgb()==c.ToArgb());
                if(k<0)throw new InvalidDataException("Unexpected sprite color");
                line[x]=Symbols[k];
            }
            rows[y]=new string(line);
        }
        File.WriteAllLines(path,rows);
    }
    static Bitmap ReadGrid(string path) {
        var lines=File.ReadAllLines(path);var b=Canvas();
        if(lines.Length!=64)throw new InvalidDataException("Expected 64 rows");
        for(int y=0;y<64;y++) {
            if(lines[y].Length!=64)throw new InvalidDataException("Expected 64 columns");
            for(int x=0;x<64;x++)if(lines[y][x]!='.') {
                int k=Symbols.IndexOf(lines[y][x]);if(k<0)throw new InvalidDataException("Invalid pixel");
                b.SetPixel(x,y,P[k]);
            }
        }
        return b;
    }
    static bool Inside(int x,int y,Point[] p) {
        bool inside=false;double px=x+.5,py=y+.5;
        for(int i=0,j=p.Length-1;i<p.Length;j=i++)
            if((p[i].Y>py)!=(p[j].Y>py)&&px<(p[j].X-p[i].X)*(py-p[i].Y)/(p[j].Y-p[i].Y)+p[i].X)inside=!inside;
        return inside;
    }
    static Point Pt(int x,int y){return new Point(x,y);}
    static Point[][] Masks = {
        new[]{Pt(41,42),Pt(45,43),Pt(48,47),Pt(48,54),Pt(45,56),Pt(40,55),Pt(40,48)},
        new[]{Pt(32,38),Pt(39,39),Pt(44,45),Pt(44,52),Pt(32,53),Pt(30,48),Pt(30,42)},
        new[]{Pt(29,39),Pt(34,40),Pt(37,46),Pt(35,51),Pt(25,52),Pt(24,46),Pt(25,42)},
        new[]{Pt(17,37),Pt(25,38),Pt(26,45),Pt(25,51),Pt(18,51),Pt(13,48),Pt(13,40)}
    };
    static Color Repair(int d,int x,int y) {
        if(d==0)return x<=41&&y<=54?(x==41?P[0]:y>50?P[1]:P[2]):Color.Transparent;
        if(d==1)return x>=40?P[3]:P[1];
        if(d==2)return P[1];
        return x>=23?P[3]:x==22?P[0]:Color.Transparent;
    }
    static double Distance(int x,int y,Point a,Point b,out double qx,out double qy) {
        double dx=b.X-a.X,dy=b.Y-a.Y,len=dx*dx+dy*dy;
        double t=len==0?0:Math.Max(0,Math.Min(1,((x-a.X)*dx+(y-a.Y)*dy)/len));
        qx=a.X+t*dx;qy=a.Y+t*dy;return (x-qx)*(x-qx)+(y-qy)*(y-qy);
    }
    static void Segment(bool[] mask,Point a,Point b,double width) {
        double dx=b.X-a.X,dy=b.Y-a.Y,len=dx*dx+dy*dy;
        if(len==0)return;
        for(int y=0;y<64;y++)for(int x=0;x<64;x++) {
            double t=((x-a.X)*dx+(y-a.Y)*dy)/len;
            double cross=Math.Abs((x-a.X)*dy-(y-a.Y)*dx)/Math.Sqrt(len);
            if(t>=0&&t<=1&&cross<=width/2)mask[y*64+x]=true;
        }
    }
    static void Joint(bool[] mask,Point p,int radius) {
        for(int y=p.Y-radius;y<=p.Y+radius;y++)for(int x=p.X-radius;x<=p.X+radius;x++)
            if(x>=0&&y>=0&&x<64&&y<64)mask[y*64+x]=true;
    }
    static Bitmap Sleeve(int d,int phase) {
        Point[][] elbows={new[]{Pt(45,48),Pt(45,49),Pt(44,49),Pt(45,50),Pt(45,48)},new[]{Pt(38,43),Pt(34,44),Pt(30,43),Pt(32,45),Pt(37,44)},new[]{Pt(26,43),Pt(30,44),Pt(34,43),Pt(32,45),Pt(28,44)},new[]{Pt(17,43),Pt(16,40),Pt(16,36),Pt(16,38),Pt(18,43)}};
        Point[][] cuffs={new[]{Pt(41,50),Pt(43,52),Pt(44,54),Pt(45,55),Pt(45,51)},new[]{Pt(34,46),Pt(29,44),Pt(25,46),Pt(29,48),Pt(37,47)},new[]{Pt(30,46),Pt(35,44),Pt(39,46),Pt(35,48),Pt(29,47)},new[]{Pt(15,40),Pt(14,36),Pt(13,32),Pt(14,34),Pt(18,45)}};
        Point a=Anchors[d],e=elbows[d][phase-1],c=cuffs[d][phase-1],h=HandAt(d,phase);
        var arm=Canvas();
        var mask=new bool[64*64];
        Segment(mask,a,e,5);Segment(mask,e,c,4);Joint(mask,a,2);Joint(mask,e,2);Joint(mask,c,2);
        for(int y=0;y<64;y++)for(int x=0;x<64;x++) {
            if(!mask[y*64+x])continue;
            double x1,y1,x2,y2,da=Distance(x,y,a,e,out x1,out y1),db=Distance(x,y,e,c,out x2,out y2);
            double qx=da<db?x1:x2,qy=da<db?y1:y2;
            bool inside=x>0&&y>0&&x<63&&y<63&&mask[y*64+x-1]&&mask[y*64+x+1]&&mask[(y-1)*64+x]&&mask[(y+1)*64+x];
            Color col=P[0];
            if(inside)col=x+y>qx+qy+.4?P[1]:P[2];
            if(inside&&da<db&&x+y<qx+qy-1)col=P[3];
            arm.SetPixel(x,y,col);
        }
        // A short cuff seam and a flat palm keep the wrist flush with the sleeve.
        for(int y=c.Y-1;y<=c.Y+1;y++)for(int x=c.X-1;x<=c.X+1;x++)
            if(x>=0&&y>=0&&x<64&&y<64&&arm.GetPixel(x,y).A==255&&!arm.GetPixel(x,y).Equals(P[0]))arm.SetPixel(x,y,P[1]);
        string[] fist=phase==3?new[]{".KKKKK.","KFFFFFK","KFFfFFK","KFFFFFK",".KKKKK."}:new[]{".KKKK.","KFFFFK","KFFfFK","KFFFFK",".KKKK."};
        int hx=h.X-3,hy=h.Y-2;
        for(int yy=0;yy<fist.Length;yy++)for(int xx=0;xx<fist[yy].Length;xx++) {
            int k=Symbols.IndexOf(fist[yy][xx]);if(k>=0)arm.SetPixel(hx+xx,hy+yy,P[k]);
        }
        // Open the outline at the wrist: a black crossbar makes a connected hand look severed.
        if(Math.Abs(c.X-h.X)>Math.Abs(c.Y-h.Y)) {
            int wx=c.X>h.X?hx+fist[0].Length-1:hx;
            for(int y=h.Y-1;y<=h.Y+1;y++)arm.SetPixel(wx,y,P[1]);
        } else {
            int wy=c.Y>h.Y?hy+fist.Length-1:hy;
            for(int x=h.X-1;x<=h.X+1;x++)arm.SetPixel(x,wy,P[1]);
        }
        if(phase==1||phase==2) {
            Point[] holds=phase==1?new[]{Pt(36,47),Pt(29,42),Pt(35,42),Pt(14,35)}:new[]{Pt(40,51),Pt(24,41),Pt(40,41),Pt(12,30)};
            using(var paper=Paper())Place(arm,paper,holds[d].X-4,holds[d].Y-4);
        }
        ValidateWrist(arm,a,h,Dirs[d]+"-"+Phases[phase]);
        return arm;
    }
    static void ValidateWrist(Bitmap arm,Point shoulder,Point hand,string name) {
        var seen=new bool[4096];var queue=new int[4096];int head=0,tail=1;
        queue[0]=shoulder.Y*64+shoulder.X;seen[queue[0]]=true;
        int[] dx={-1,1,0,0},dy={0,0,-1,1};
        while(head<tail) {
            int cell=queue[head++],x=cell%64,y=cell/64;
            if(Math.Abs(x-hand.X)<=1&&Math.Abs(y-hand.Y)<=1&&Skin(arm.GetPixel(x,y)))return;
            for(int k=0;k<4;k++) {
                int xx=x+dx[k],yy=y+dy[k];if(xx<0||xx>=64||yy<0||yy>=64)continue;
                int next=yy*64+xx;Color c=arm.GetPixel(xx,yy);
                if(!seen[next]&&c.A==255&&c.ToArgb()!=P[0].ToArgb()){seen[next]=true;queue[tail++]=next;}
            }
        }
        throw new InvalidDataException(name+" has a dark gap between sleeve and hand");
    }
    static Bitmap Paper() {
        string[] rows={"........","..KKK...",".KFFFFK.","KFFmFFK.","KFfFrFK.",".KFFmK..","..KKK...","........"};
        var paper=Canvas(8,8);
        for(int y=0;y<8;y++)for(int x=0;x<8;x++) {
            char ch=rows[y][x];int k=Symbols.IndexOf(ch);if(k>=0)paper.SetPixel(x,y,P[k]);
        }
        return paper;
    }
    static bool Skin(Color c) { return c.A==255&&(c.ToArgb()==P[5].ToArgb()||c.ToArgb()==P[6].ToArgb()); }
    static int[][] Components(Bitmap b,bool skinOnly=false) {
        var seen=new bool[4096];var parts=new int[4096][];int partCount=0;
        int[] dx={-1,1,0,0},dy={0,0,-1,1};
        for(int y=0;y<64;y++)for(int x=0;x<64;x++) {
            int start=y*64+x;Color col=b.GetPixel(x,y);
            if(seen[start]||col.A==0||(skinOnly&&!Skin(col)))continue;
            var q=new int[4096];int head=0,tail=1;q[0]=start;seen[start]=true;
            while(head<tail) {
                int cell=q[head++],cx=cell%64,cy=cell/64;
                for(int k=0;k<4;k++) {
                    int xx=cx+dx[k],yy=cy+dy[k];if(xx<0||xx>=64||yy<0||yy>=64)continue;
                    int next=yy*64+xx;Color c=b.GetPixel(xx,yy);
                    if(!seen[next]&&c.A>0&&(!skinOnly||Skin(c))){seen[next]=true;q[tail++]=next;}
                }
            }
            var part=new int[tail];Array.Copy(q,part,tail);parts[partCount++]=part;
        }
        var result=new int[partCount][];for(int i=0;i<partCount;i++)result[i]=parts[i];
        for(int i=1;i<partCount;i++)if(result[i].Length>result[0].Length){var swap=result[0];result[0]=result[i];result[i]=swap;}
        return result;
    }
    static void CleanCutEdges(Bitmap original,Bitmap body,Bitmap rest,bool[] selected) {
        // Diagonal-only scraps belong to the removed sleeve, not to the exposed torso.
        for(int pass=0;pass<2;pass++) {
            var trim=new int[4096];int trimCount=0;
            for(int y=37;y<54;y++)for(int x=1;x<63;x++)if(selected[y*64+x]&&body.GetPixel(x,y).ToArgb()==P[0].ToArgb()) {
                int adjacent=0;foreach(Point q in new[]{Pt(x-1,y),Pt(x+1,y),Pt(x,y-1),Pt(x,y+1)})if(body.GetPixel(q.X,q.Y).A>0)adjacent++;
                if(adjacent<=1)trim[trimCount++]=y*64+x;
            }
            for(int i=0;i<trimCount;i++){int cell=trim[i];body.SetPixel(cell%64,cell/64,Color.Transparent);rest.SetPixel(cell%64,cell/64,original.GetPixel(cell%64,cell/64));}
        }
        var parts=Components(body);
        for(int i=1;i<parts.Length;i++)foreach(int cell in parts[i]) {
            body.SetPixel(cell%64,cell/64,Color.Transparent);rest.SetPixel(cell%64,cell/64,original.GetPixel(cell%64,cell/64));
        }
    }
    static void ValidateConnected(Bitmap b,string name) {
        var parts=Components(b);
        if(parts.Length!=1)throw new InvalidDataException(name+" contains detached pixels (four-neighbor connectivity)");
    }
    static void MakeSources(string spriteRoot,string root) {
        string source=Path.Combine(root,"source");Directory.CreateDirectory(source);
        for(int d=0;d<4;d++) {
            string path=d==0?Path.Combine(spriteRoot,"boogi-idle-64.png"):Path.Combine(spriteRoot,"movement","idle-"+Dirs[d]+".png");
            using(var original=new Bitmap(path))using(var body=(Bitmap)original.Clone())using(var rest=Canvas()) {
                var selected=new bool[4096];
                for(int y=0;y<64;y++)for(int x=0;x<64;x++)selected[y*64+x]=Inside(x,y,Masks[d]);
                // Remove the whole old hand, including pixels just outside the sleeve polygon.
                foreach(var skin in Components(original,true)) {
                    bool touched=false;foreach(int cell in skin)if(selected[cell]){touched=true;break;}
                    if(touched)foreach(int cell in skin)selected[cell]=true;
                }
                for(int y=0;y<64;y++)for(int x=0;x<64;x++)if(selected[y*64+x]) {
                    Color col=original.GetPixel(x,y);if(col.A==0)continue;
                    bool skin=Skin(col);
                    // Keep shell panels in the body layer when the sleeve overlaps the backpack.
                    bool shell=d==1&&x>=40||d==2&&x<=25||d==3&&x>=23;
                    if(shell&&!skin)continue;
                    rest.SetPixel(x,y,col);body.SetPixel(x,y,Repair(d,x,y));
                }
                CleanCutEdges(original,body,rest,selected);ValidateConnected(body,"body-"+Dirs[d]);
                Grid(body,Path.Combine(source,"body-"+Dirs[d]+".grid.txt"));
                Grid(rest,Path.Combine(source,"arm-"+Dirs[d]+"-idle.grid.txt"));
                for(int phase=1;phase<Phases.Length;phase++)using(var arm=Sleeve(d,phase)) {
                    ValidateConnected(arm,Dirs[d]+"-"+Phases[phase]);Grid(arm,Path.Combine(source,"arm-"+Dirs[d]+"-"+Phases[phase]+".grid.txt"));
                }
            }
        }
    }
    static void Gif(Bitmap[] frames,string path,int scale,int[] durations) {
        int w=frames[0].Width*scale,h=frames[0].Height*scale;
        using(var file=File.Create(path))using(var bw=new BinaryWriter(file)) {
            bw.Write(System.Text.Encoding.ASCII.GetBytes("GIF89a"));bw.Write((ushort)w);bw.Write((ushort)h);bw.Write(new byte[]{0xF3,0,0,0,0,0});
            foreach(Color c in P)bw.Write(new byte[]{c.R,c.G,c.B});bw.Write(new byte[]{BG.R,BG.G,BG.B});
            bw.Write(new byte[]{0x21,0xFF,11});bw.Write(System.Text.Encoding.ASCII.GetBytes("NETSCAPE2.0"));bw.Write(new byte[]{3,1,0,0,0});
            for(int f=0;f<frames.Length;f++) {
                bw.Write(new byte[]{0x21,0xF9,4,9});bw.Write((ushort)(durations[f]/10));bw.Write(new byte[]{0,0,0x2C});bw.Write((ushort)0);bw.Write((ushort)0);bw.Write((ushort)w);bw.Write((ushort)h);bw.Write((byte)0);bw.Write((byte)4);
                using(var packed=new MemoryStream()) {
                    int buffer=0,bits=0,group=0;
                    for(int i=-1;i<=w*h;i++) {
                        int code;
                        if(i==-1)code=16;else if(i==w*h)code=17;else {
                            if(group==10){buffer|=16<<bits;bits+=5;while(bits>=8){packed.WriteByte((byte)(buffer&255));buffer>>=8;bits-=8;}group=0;}
                            Color c=frames[f].GetPixel((i%w)/scale,(i/w)/scale);code=c.A==0?0:15;
                            if(c.A!=0)for(int k=0;k<P.Length;k++)if(c.ToArgb()==P[k].ToArgb()){code=k+1;break;}group++;
                        }
                        buffer|=code<<bits;bits+=5;while(bits>=8){packed.WriteByte((byte)(buffer&255));buffer>>=8;bits-=8;}
                    }
                    if(bits>0)packed.WriteByte((byte)(buffer&255));byte[] data=packed.ToArray();
                    for(int i=0;i<data.Length;i+=255){int len=Math.Min(255,data.Length-i);bw.Write((byte)len);bw.Write(data,i,len);}bw.Write((byte)0);
                }
            }
            bw.Write((byte)0x3B);
        }
    }
    public static void Export(string spriteRoot,string root,bool rebuild,bool detailedPreviews) {
        string[] folders={"source","bodies","arms","arms-front","arms-back","combined"};foreach(string f in folders)Directory.CreateDirectory(Path.Combine(root,f));
        if(rebuild||!File.Exists(Path.Combine(root,"source","body-down.grid.txt")))MakeSources(spriteRoot,root);
        var sheet=Canvas(64*Phases.Length,256);var armSheet=Canvas(64*Phases.Length,256);var bodies=Canvas(256,64);var board=Canvas(216,288);
        using(Graphics g=Graphics.FromImage(board))g.Clear(BG);
        var previews=new Bitmap[Phases.Length];for(int i=0;i<Phases.Length;i++){previews[i]=Canvas(240,240);using(Graphics g=Graphics.FromImage(previews[i]))g.Clear(BG);}
        int[] durations={350,110,70,70,80,140};
        using(var paper=Paper()) {
            Save(paper,Path.Combine(root,"paper-ball.png"));
            for(int d=0;d<4;d++)using(var body=ReadGrid(Path.Combine(root,"source","body-"+Dirs[d]+".grid.txt"))) {
                ValidateConnected(body,"body-"+Dirs[d]);
                Save(body,Path.Combine(root,"bodies",Dirs[d]+".png"));Place(bodies,body,d*64,0);
                var dirPreview=new Bitmap[Phases.Length];
                for(int phase=0;phase<Phases.Length;phase++)using(var arm=ReadGrid(Path.Combine(root,"source","arm-"+Dirs[d]+"-"+Phases[phase]+".grid.txt")))using(var front=Canvas())using(var back=Canvas())using(var composed=Canvas()) {
                    if(phase>0){ValidateConnected(arm,Dirs[d]+"-"+Phases[phase]+" arm");ValidateWrist(arm,Anchors[d],HandAt(d,phase),Dirs[d]+"-"+Phases[phase]);}
                    for(int y=0;y<64;y++)for(int x=0;x<64;x++) {
                        Color col=arm.GetPixel(x,y);if(col.A==0)continue;
                        bool behind=y<(d==0?42:37)&&body.GetPixel(x,y).A==255;
                        (behind?back:front).SetPixel(x,y,col);
                    }
                    Place(composed,back,0,0);Place(composed,body,0,0);Place(composed,front,0,0);
                    ValidateConnected(composed,Dirs[d]+"-"+Phases[phase]+" composite");
                    string name=Dirs[d]+"-"+Phases[phase]+".png";
                    Save(arm,Path.Combine(root,"arms",name));Save(front,Path.Combine(root,"arms-front",name));Save(back,Path.Combine(root,"arms-back",name));Save(composed,Path.Combine(root,"combined",name));
                    Place(sheet,composed,phase*64,d*64);Place(armSheet,arm,phase*64,d*64);
                    if(phase==3){Place(board,body,4,d*72+4);Place(board,arm,76,d*72+4);Place(board,composed,148,d*72+4);}
                    var scene=Canvas(112,112);using(Graphics g=Graphics.FromImage(scene))g.Clear(BG);Place(scene,composed,24,24);
                    if(phase>=3) {
                        int distance=phase==3?0:phase==4?8:18,dx=d==1?-distance:d==2?distance:0,dy=d==0?distance:d==3?-distance:0;
                        Place(scene,paper,24+Muzzles[d].X+dx-4,24+Muzzles[d].Y+dy-4);
                    }
                    dirPreview[phase]=scene;Place(previews[phase],scene,4+(d%2)*120,4+(d/2)*120);
                }
                if(detailedPreviews)Gif(dirPreview,Path.Combine(root,"attack-"+Dirs[d]+".gif"),4,durations);foreach(var b in dirPreview)b.Dispose();
            }
        }
        Save(sheet,Path.Combine(root,"attack-sheet.png"));Save(armSheet,Path.Combine(root,"arm-sheet.png"));Save(bodies,Path.Combine(root,"body-sheet.png"));
        using(var s=Scale(sheet,4))Save(s,Path.Combine(root,"attack-sheet-4x.png"));
        if(detailedPreviews)using(var s=Scale(armSheet,4))Save(s,Path.Combine(root,"arm-sheet-4x.png"));
        using(var s=Scale(board,3))Save(s,Path.Combine(root,"layers-preview.png"));
        Gif(previews,Path.Combine(root,"attack-preview.gif"),3,durations);
        if(detailedPreviews)using(var s=Scale(previews[3],3))Save(s,Path.Combine(root,"attack-release-preview.png"));
        foreach(var b in previews)b.Dispose();sheet.Dispose();armSheet.Dispose();bodies.Dispose();board.Dispose();
    }
}
'@
$attackSpriteRoot = Split-Path -Parent $PSScriptRoot
[BoogiAttackV1]::Export($attackSpriteRoot, $PSScriptRoot, $RebuildSources.IsPresent, $DetailedPreviews.IsPresent)
$attackDirections = @('down','left','right','up')
$attackAnchors = @(@(42,44),@(34,40),@(30,40),@(21,39))
$attackMuzzles = @(@(44,60),@(16,46),@(48,46),@(13,25))
$attackStates = @('idle','windup','swing','release','follow','recover')
$attackAnimations = [ordered]@{}
for ($attackDirectionIndex=0; $attackDirectionIndex -lt 4; $attackDirectionIndex++) {
    $attackDirection = $attackDirections[$attackDirectionIndex]
    $attackAnimations[$attackDirection] = [ordered]@{
        body="bodies/$attackDirection.png"; shoulder=$attackAnchors[$attackDirectionIndex]; muzzle=$attackMuzzles[$attackDirectionIndex]
        frames=@($attackStates | ForEach-Object {
            $attackPhaseIndex = [Array]::IndexOf($attackStates, $_)
            $attackHand = [BoogiAttackV1]::HandAt($attackDirectionIndex, $attackPhaseIndex)
            [ordered]@{state=$_;hand=@($attackHand.X,$attackHand.Y);front="arms-front/$attackDirection-$_.png";back="arms-back/$attackDirection-$_.png";combined="combined/$attackDirection-$_.png"}
        })
    }
}
[ordered]@{schemaVersion=2;frameWidth=64;frameHeight=64;columns=6;rows=4;renderOrder=@('backArm','body','frontArm','projectile');phases=$attackStates;attackDurationsMs=@(50,30,40,50,70);releasePhase='release';releaseFrame=3;loop=$false;previewDurationsMs=@(350,110,70,70,80,140);projectile='paper-ball.png';animations=$attackAnimations} | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath (Join-Path $PSScriptRoot 'atlas.json') -Encoding utf8
