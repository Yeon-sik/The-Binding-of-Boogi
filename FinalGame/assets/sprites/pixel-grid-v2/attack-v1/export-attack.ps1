param([switch]$RebuildSources,[switch]$RebuildBodySources,[switch]$RebuildArmSources,[switch]$DetailedPreviews)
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
    static readonly string[] Phases = {"drop-start","drop-mid","drop-end","idle"};
    static readonly Point[] Anchors = {new Point(40,44),new Point(34,40),new Point(30,40),new Point(21,39)};
    static readonly Point[] RestHands = {new Point(42,52),new Point(38,49),new Point(28,48),new Point(17,46)};
    static readonly int[] RotationSigns = {1,-1,1,-1};
    static readonly double[] StartAngles = {0,180,0,225};
    static readonly int[] ArcAngles = {0,45,90,0};
    static readonly double[] ArmLengths = {6,6.5,6.5,6};
    static readonly double[] ShoulderHalfWidths = {3.25,4.3,4.3,3.25};
    static readonly double[] CuffHalfWidths = {3,3.5,3.5,3};
    static readonly double[] HandHalfWidths = {3,3.4,3.4,3};
    static readonly int[] ReleaseFrames = {1,1,1,1};
    static readonly Point[] Aim = {new Point(0,1),new Point(-1,0),new Point(1,0),new Point(0,-1)};
    const int SheetColumns = 4;
    public static bool IsRestAt(int phase) { return phase==Phases.Length-1; }
    static void ArmAxis(int d,int phase,out double dx,out double dy,out double length) {
        if(IsRestAt(phase)) {
            double x=RestHands[d].X-Anchors[d].X,y=RestHands[d].Y-Anchors[d].Y;
            length=Math.Sqrt(x*x+y*y);dx=x/length;dy=y/length;return;
        }
        length=ArmLengths[d];
        double angle=(StartAngles[d]+RotationSigns[d]*ArcAngles[phase])*Math.PI/180;
        dx=Math.Cos(angle);dy=Math.Sin(angle);
    }
    public static Point HandAt(int direction,int phase) {
        if(IsRestAt(phase))return RestHands[direction];
        double dx,dy,length;ArmAxis(direction,phase,out dx,out dy,out length);
        return Pt(Anchors[direction].X+(int)Math.Round(dx*length),Anchors[direction].Y+(int)Math.Round(dy*length));
    }
    public static int ReleaseAt(int direction) { return ReleaseFrames[direction]; }
    public static int RotationAt(int direction,int phase) { return RotationSigns[direction]*ArcAngles[phase]; }
    public static double StartAt(int direction) { return StartAngles[direction]; }
    public static double LengthAt(int direction) { return ArmLengths[direction]; }
    public static double WidthAt(int direction) { return ShoulderHalfWidths[direction]*2; }
    public static double CuffAt(int direction) { return CuffHalfWidths[direction]*2; }
    public static Point MuzzleAt(int direction) {
        Point hand=HandAt(direction,ReleaseFrames[direction]);
        return Pt(hand.X+Aim[direction].X*4,hand.Y+Aim[direction].Y*4);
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
    static void SplitPaint(Bitmap combined,Bitmap fill,Bitmap outline) {
        for(int y=0;y<64;y++)for(int x=0;x<64;x++) {
            Color c=combined.GetPixel(x,y);if(c.A==0)continue;
            (c.ToArgb()==P[0].ToArgb()?outline:fill).SetPixel(x,y,c);
        }
    }
    static void ValidatePaint(Bitmap fill,Bitmap outline,string name) {
        for(int y=0;y<64;y++)for(int x=0;x<64;x++) {
            Color f=fill.GetPixel(x,y),o=outline.GetPixel(x,y);
            if(f.A>0&&o.A>0)throw new InvalidDataException(name+" fill and outline overlap");
            if(f.A>0&&f.ToArgb()==P[0].ToArgb())throw new InvalidDataException(name+" fill contains outline ink");
            if(o.A>0&&o.ToArgb()!=P[0].ToArgb())throw new InvalidDataException(name+" outline contains paint");
        }
    }
    static Bitmap MergePaint(Bitmap fill,Bitmap outline,string name) {
        ValidatePaint(fill,outline,name);var merged=Canvas();Place(merged,fill,0,0);Place(merged,outline,0,0);return merged;
    }
    static void EnsurePaintSources(string spriteRoot,string root,bool rebuildBody,bool rebuildArms) {
        string source=Path.Combine(root,"source");
        for(int d=0;d<4;d++) {
            string bodyFill=Path.Combine(source,"body-fill-"+Dirs[d]+".grid.txt"),bodyOutline=Path.Combine(source,"body-outline-"+Dirs[d]+".grid.txt"),jointPath=Path.Combine(source,"joint-"+Dirs[d]+".grid.txt");
            if(rebuildBody||!File.Exists(bodyFill)||!File.Exists(bodyOutline)||!File.Exists(jointPath)) {
                using(var body=ReadGrid(Path.Combine(source,"body-"+Dirs[d]+".grid.txt")))
                using(var joint=Canvas())using(var fill=Canvas())using(var outline=Canvas()) {
                    // Own only real torso pixels at the shoulder. Never graft the removed sleeve back onto the body.
                    RefineBodyContours(body,d);
                    Point a=Anchors[d];
                    for(int y=a.Y-1;y<=a.Y+1;y++)for(int x=a.X-1;x<=a.X+1;x++) {
                        if(body.GetPixel(x,y).A==0)continue;
                        if(d==0&&body.GetPixel(x,y).ToArgb()==P[0].ToArgb())continue;
                        if(InShoulderSeam(d,x,y)&&body.GetPixel(x,y).ToArgb()==P[0].ToArgb())continue;
                        joint.SetPixel(x,y,P[0]);
                    }
                    SplitPaint(body,fill,outline);Grid(fill,bodyFill);Grid(outline,bodyOutline);Grid(joint,jointPath);
                }
            }
            for(int phase=0;phase<Phases.Length;phase++) {
                string stem=Dirs[d]+"-"+Phases[phase],armFill=Path.Combine(source,"arm-fill-"+stem+".grid.txt"),armOutline=Path.Combine(source,"arm-outline-"+stem+".grid.txt");
                if(rebuildArms||!File.Exists(armFill)||!File.Exists(armOutline)) {
                    using(var arm=ReadGrid(Path.Combine(source,"arm-"+stem+".grid.txt")))using(var fill=Canvas())using(var outline=Canvas()) {
                        SplitPaint(arm,fill,outline);Grid(fill,armFill);Grid(outline,armOutline);
                    }
                }
            }
        }
    }
    static void ApplyJointOwnership(Bitmap armFill,Bitmap armOutline,Bitmap joint) {
        for(int y=0;y<64;y++)for(int x=0;x<64;x++)if(joint.GetPixel(x,y).A>0) {
            armFill.SetPixel(x,y,Color.Transparent);armOutline.SetPixel(x,y,Color.Transparent);
        }
    }
    static bool InShoulderSeam(int d,int x,int y) {
        if(d!=0&&d!=3)return false;
        Point a=Anchors[d];return x>=a.X-1&&x<=a.X&&y>=a.Y-1&&y<=a.Y+1;
    }
    static bool UnionOpaque(Bitmap body,Bitmap fill,Bitmap outline,int x,int y) {
        return x>=0&&x<64&&y>=0&&y<64&&(body.GetPixel(x,y).A>0||fill.GetPixel(x,y).A>0||outline.GetPixel(x,y).A>0);
    }
    static void BlendShoulderSeam(Bitmap body,Bitmap fill,Bitmap outline,Bitmap joint,int d) {
        if(d!=3)return;
        Point a=Anchors[d];
        for(int y=a.Y-1;y<=a.Y+1;y++)for(int x=a.X-1;x<=a.X;x++) {
            if(joint.GetPixel(x,y).A>0||Skin(fill.GetPixel(x,y))||Skin(body.GetPixel(x,y)))continue;
            // Replace only an internal black divide, never an exterior silhouette pixel.
            if(!UnionOpaque(body,fill,outline,x,y)||!UnionOpaque(body,fill,outline,x-1,y)||!UnionOpaque(body,fill,outline,x+1,y)||
                !UnionOpaque(body,fill,outline,x,y-1)||!UnionOpaque(body,fill,outline,x,y+1))continue;
            fill.SetPixel(x,y,P[1]);outline.SetPixel(x,y,Color.Transparent);
        }
    }
    static void ValidateJointOwnership(Bitmap body,Bitmap joint,string name) {
        for(int y=0;y<64;y++)for(int x=0;x<64;x++)if(joint.GetPixel(x,y).A>0) {
            if(joint.GetPixel(x,y).ToArgb()!=P[0].ToArgb()||body.GetPixel(x,y).A!=255)
                throw new InvalidDataException(name+" shoulder mask must be owned by an opaque body pixel");
        }
    }
    static void ValidateShoulderFabric(Bitmap combined,int d,int phase) {
        if(d!=0&&d!=3)return;
        Point seed=d==0?Pt(Anchors[d].X-2,Anchors[d].Y):Pt(Anchors[d].X,Anchors[d].Y+2),hand=HandAt(d,phase);
        if(combined.GetPixel(seed.X,seed.Y).A==0||combined.GetPixel(seed.X,seed.Y).ToArgb()==P[0].ToArgb())
            throw new InvalidDataException(Dirs[d]+" shoulder fabric seed is blocked");
        var seen=new bool[4096];var queue=new int[4096];int head=0,tail=1;
        queue[0]=seed.Y*64+seed.X;seen[queue[0]]=true;
        int[] dx={-1,1,0,0},dy={0,0,-1,1};
        while(head<tail) {
            int cell=queue[head++],x=cell%64,y=cell/64;
            if(Math.Abs(x-hand.X)<=1&&Math.Abs(y-hand.Y)<=1&&Skin(combined.GetPixel(x,y)))return;
            for(int k=0;k<4;k++) {
                int xx=x+dx[k],yy=y+dy[k];if(xx<0||xx>=64||yy<0||yy>=64)continue;
                int next=yy*64+xx;Color c=combined.GetPixel(xx,yy);
                if(!seen[next]&&c.A>0&&c.ToArgb()!=P[0].ToArgb()){seen[next]=true;queue[tail++]=next;}
            }
        }
        throw new InvalidDataException(Dirs[d]+"-"+Phases[phase]+" has a black gap between torso and sleeve");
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
    static void RepairBackBody(Bitmap original,Bitmap body) {
        // The removed sleeve had also carried the torso flank and the shell's left panel.
        // Restore that exposed surface beneath the moving arm, inside the original silhouette.
        for(int y=38;y<=50;y++) {
            Color shell=original.GetPixel(22,y);
            if(shell.A>0&&!Skin(shell))body.SetPixel(22,y,shell);
            for(int x=20;x<=21;x++) {
                if(y==38&&x==20)continue;
                if(original.GetPixel(x,y).A==0)continue;
                body.SetPixel(x,y,x==20||y==38?P[0]:P[1]);
            }
        }
    }
    static void RefineBodyContours(Bitmap body,int d) {
        using var protectedPanels=(Bitmap)body.Clone();
        // Pixel-by-pixel coat contours, traced independently of any arm pose.
        if(d==0) {
            int[] right={41,41,41,42,42,42,42,42,42,41,41,41,41};
            for(int y=42;y<=54;y++)for(int x=39;x<=46;x++) {
                int edge=right[y-42];Color c=Color.Transparent;
                if(x==edge)c=P[0];
                else if(x<edge)c=y>=51||y>=45&&x==edge-1?P[1]:P[2];
                body.SetPixel(x,y,c);
            }
        } else if(d==1) {
            int[] right={38,39,39,39,39,39,39,39,39,39,38,38,37};
            for(int y=39;y<=51;y++)for(int x=32;x<=39;x++) {
                int edge=right[y-39];Color c=x>=edge?P[0]:P[1];
                if(x<edge&&((y==39&&x<=34)||(y==40&&x<=33)||(y==41&&x==32)))c=P[2];
                body.SetPixel(x,y,c);
            }
        } else if(d==2) {
            int[] left={26,26,25,25,25,25,25,25,25,26,26,27,28};
            for(int y=39;y<=51;y++)for(int x=25;x<=34;x++) {
                int edge=left[y-39];Color old=body.GetPixel(x,y);
                Color c=x<=edge?P[0]:P[1];
                if(x<edge&&(old.ToArgb()==P[3].ToArgb()||old.ToArgb()==P[4].ToArgb()))c=old;
                if(x>edge&&((y==39&&x>=29&&x<=32)||(y==40&&x>=29&&x<=31)||(y==41&&x>=29&&x<=30)))c=P[2];
                body.SetPixel(x,y,c);
            }
        } else {
            int[] left={21,20,20,19,19,19,19,19,19,19,20,20,20,20,21};
            for(int y=38;y<=52;y++)for(int x=18;x<=21;x++) {
                int edge=left[y-38];body.SetPixel(x,y,x<edge?Color.Transparent:x==edge?P[0]:P[1]);
            }
        }
        // Shell panels sit behind the coat seam; contour edits must not repaint them.
        for(int y=0;y<64;y++)for(int x=0;x<64;x++) {
            Color c=protectedPanels.GetPixel(x,y);
            if(c.ToArgb()==P[3].ToArgb()||c.ToArgb()==P[4].ToArgb())body.SetPixel(x,y,c);
        }
    }
    static double SleeveHalfWidth(int d,double v,double length) {
        double width=v<0?ShoulderHalfWidths[d]+v*.4:ShoulderHalfWidths[d]-(ShoulderHalfWidths[d]-CuffHalfWidths[d])*Math.Min(1,v/Math.Max(1,length-1.2));
        // Recess only the shoulder root, keeping the approved sleeve and cuff volume.
        return Math.Min(width,1.6+Math.Max(-.5,v)*1.2);
    }
    static Bitmap FrontSleeve(int phase) {
        var arm=Canvas();
        if(phase==0) {
            using(var lowered=FrontSleeve(2))for(int y=0;y<64;y++)for(int x=0;x<64;x++) {
                Color c=lowered.GetPixel(x,y);if(c.A==0)continue;
                arm.SetPixel(40+y-44,44-(x-40),c);
            }
        } else {
            int sx,sy;string[] rows;
            if(phase==1) {
                sx=39;sy=43;rows=new[]{
                    "..KKK....",
                    ".KSSSK...",
                    "KNSSSK...",
                    ".KNNSFK..",
                    ".KNNFFFK.",
                    "..KFFFFfK",
                    "...KFffK.",
                    "....KffK.",
                    ".....KK.."
                };
            } else if(phase==2) {
                sx=38;sy=44;rows=new[]{
                    ".KKK..",
                    "KSSKK.",
                    "KSSSNK",
                    "KNNNNK",
                    "KFFFFK",
                    "KFFFFK",
                    "KFFFfK",
                    ".KffK.",
                    "..KK.."
                };
            } else {
                sx=38;sy=44;rows=new[]{
                    ".KKK....",
                    ".KSSKK..",
                    "KSSSNK..",
                    ".KSSNNK.",
                    ".KSSNNK.",
                    ".KNNNNK.",
                    ".KNNNNK.",
                    "..KFFFFK",
                    "..KFFFFK",
                    "..KFFFfK",
                    "...KffK.",
                    "....KK.."
                };
            }
            // Match the fixed arm's six-pixel sleeve and compact fourteen-pixel mitten.
            for(int y=0;y<rows.Length;y++)for(int x=0;x<rows[y].Length;x++) {
                int k=Symbols.IndexOf(rows[y][x]);if(k>=0)arm.SetPixel(sx+x,sy+y,P[k]);
            }
        }
        ValidateWrist(arm,Anchors[0],HandAt(0,phase),"down-"+Phases[phase]);
        ValidateStraight(arm,0,phase);
        return arm;
    }
    static Bitmap BackSleeve(int phase) {
        var arm=Canvas();
        if(phase==2) {
            using(var raised=BackSleeve(0))for(int y=0;y<64;y++)for(int x=0;x<64;x++) {
                Color c=raised.GetPixel(x,y);if(c.A==0)continue;
                arm.SetPixel(21+y-39,39-(x-21),c);
            }
        } else {
            int sx,sy;string[] rows;
            if(phase==0) {
                sx=14;sy=32;rows=new[]{
                    "..KK.....",
                    ".KKfK....",
                    ".KffFK...",
                    "KfFFFFK..",
                    ".KFFFNNK.",
                    "..KFSNNK.",
                    "...KSSSNK",
                    "...KKSSK.",
                    ".....KK.."
                };
            } else if(phase==1) {
                sx=13;sy=36;rows=new[]{
                    "..KKKKK..",
                    ".KfFFNNK.",
                    "KfFFFNSKK",
                    "KfFFFNSSK",
                    ".KFFKNSSK",
                    "..KKKKKK."
                };
            } else {
                sx=15;sy=39;rows=new[]{
                    ".....KKK.",
                    "....KSSK.",
                    "...KSSSNK",
                    "..KSSNNK.",
                    ".KNNNNK..",
                    "KFFKKK...",
                    "KFFFFK...",
                    "KFFFFK...",
                    ".KFFfK...",
                    "..KKK...."
                };
            }
            // Match the fixed back-view hand's thirteen-pixel mask and resting height.
            for(int y=0;y<rows.Length;y++)for(int x=0;x<rows[y].Length;x++) {
                int k=Symbols.IndexOf(rows[y][x]);if(k>=0)arm.SetPixel(sx+x,sy+y,P[k]);
            }
        }
        ValidateWrist(arm,Anchors[3],HandAt(3,phase),"up-"+Phases[phase]);
        ValidateStraight(arm,3,phase);
        return arm;
    }
    static Bitmap Sleeve(int d,int phase) {
        if(d==0)return FrontSleeve(phase);
        if(d==3)return BackSleeve(phase);
        // Match the approved hoodie's fuller sleeve and fist on one short, straight axis.
        double dx,dy,length;ArmAxis(d,phase,out dx,out dy,out length);
        Point a=Anchors[d];var arm=Canvas();var mask=new bool[4096];
        for(int y=0;y<64;y++)for(int x=0;x<64;x++) {
            double u=-(x-a.X)*dy+(y-a.Y)*dx,v=(x-a.X)*dx+(y-a.Y)*dy;
            double width=SleeveHalfWidth(d,v,length);
            bool sleeve=v>=-.5&&v<=length-1.2&&Math.Abs(u)<=width;
            bool hand=v>=length-1.7&&v<=length+2.5&&Math.Abs(u)<=HandHalfWidths[d];
            if(v>length+1.5&&Math.Abs(u)>HandHalfWidths[d]-.9)hand=false;
            mask[y*64+x]=sleeve||hand;
        }
        for(int y=1;y<63;y++)for(int x=1;x<63;x++)if(mask[y*64+x]) {
            double u=-(x-a.X)*dy+(y-a.Y)*dx,v=(x-a.X)*dx+(y-a.Y)*dy;
            bool inside=mask[y*64+x-1]&&mask[y*64+x+1]&&mask[(y-1)*64+x]&&mask[(y+1)*64+x];
            bool skinZone=v>=length-1.2;
            double halfWidth=skinZone?HandHalfWidths[d]-(v>length+1.5?.9:0):SleeveHalfWidth(d,v,length);
            bool shadowSide=Math.Abs(dx-dy)<.25?u>0:u*(dx-dy)>0;
            double stroke=skinZone?(shadowSide?1.65:1.2):(shadowSide?1.85:1.3);
            // Preserve the approved palm pixels; match the sleeve's contour without shrinking the hand.
            bool contour=!skinZone&&(Math.Abs(u)>halfWidth-stroke);
            Color col=P[0];
            if(inside&&!contour) {
                if(v>=length-1.2)col=u>.8||v>length+1.2?P[6]:P[5];
                else if(v>=length-2.4)col=P[1];
                else col=u>.6?P[1]:P[2];
            }
            arm.SetPixel(x,y,col);
        }
        ValidateWrist(arm,a,HandAt(d,phase),Dirs[d]+"-"+Phases[phase]);
        ValidateStraight(arm,d,phase);
        return arm;
    }
    static void ValidateStraight(Bitmap arm,int d,int phase) {
        double dx,dy,length;ArmAxis(d,phase,out dx,out dy,out length);
        Point a=Anchors[d];
        for(int y=0;y<64;y++)for(int x=0;x<64;x++)if(arm.GetPixel(x,y).A>0) {
            double u=-(x-a.X)*dy+(y-a.Y)*dx,v=(x-a.X)*dx+(y-a.Y)*dy;
            double handTip=d==0&&IsRestAt(phase)?3.3:2.51;
            if(Math.Abs(u)>ShoulderHalfWidths[d]+.01||v< -.51||v>length+handTip)
                throw new InvalidDataException(Dirs[d]+"-"+Phases[phase]+" bends or stretches away from its straight arm axis");
        }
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
    static Bitmap Paper(string root,int phase=0) {
        string[] rows=File.ReadAllLines(Path.Combine(root,"source","paper-ball-"+phase+".grid.txt"));
        if(rows.Length!=16)throw new InvalidDataException("Expected16 paper rows");
        var paper=Canvas(16,16);
        for(int y=0;y<16;y++)for(int x=0;x<16;x++) {
            if(rows[y].Length!=16)throw new InvalidDataException("Expected16 paper columns");
            char ch=rows[y][x];if(ch=='.')continue;int k=Symbols.IndexOf(ch);
            if(k<0)throw new InvalidDataException("Paper palette mismatch");paper.SetPixel(x,y,P[k]);
        }
        ValidateConnected(paper,"paper-"+phase);
        return paper;
    }
    static void ExportPaper(string spriteRoot,string root){
        var phases=new Bitmap[4];var previews=new Bitmap[4];
        try{using(var sheet=Canvas(64,16))using(var size=Canvas(128,72)){
            using(Graphics g=Graphics.FromImage(size))g.Clear(Color.FromArgb(42,46,52));
            using(var player=new Bitmap(Path.Combine(root,"combined","right-drop-mid.png")))Place(size,player,4,4);
            using(var old=new Bitmap(Path.Combine(root,"source","paper-ball-before.png")))Place(size,old,76,34);
            for(int phase=0;phase<4;phase++){
                phases[phase]=Paper(root,phase);Save(phases[phase],Path.Combine(root,"paper-ball-"+phase+".png"));Place(sheet,phases[phase],phase*16,0);
                previews[phase]=Canvas(24,24);using(Graphics g=Graphics.FromImage(previews[phase]))g.Clear(BG);Place(previews[phase],phases[phase],4,4);
            }
            Save(phases[0],Path.Combine(root,"paper-ball.png"));Save(sheet,Path.Combine(root,"paper-ball-sheet.png"));
            using(var large=Scale(sheet,8))Save(large,Path.Combine(root,"paper-ball-sheet-8x.png"));
            Place(size,phases[0],102,30);using(var large=Scale(size,4))Save(large,Path.Combine(root,"paper-ball-size-preview.png"));
            Gif(previews,Path.Combine(root,"paper-ball-preview.gif"),6,new[]{80,80,80,80});
            var flight=new Bitmap[24];try{
                for(int frame=0;frame<flight.Length;frame++){
                    int time=frame*40,attack=time<40?0:time<100?1:time<180?2:3;
                    flight[frame]=Canvas(240,96);using(Graphics g=Graphics.FromImage(flight[frame]))g.Clear(BG);
                    using(var player=new Bitmap(Path.Combine(root,"combined","right-"+Phases[attack]+".png")))Place(flight[frame],player,8,16);
                    if(time>=40){int age=time-40;Place(flight[frame],phases[age/80%4],40+age*22/50,53);}
                }
                var delays=new int[24];for(int i=0;i<24;i++)delays[i]=80;
                Gif(flight,Path.Combine(root,"paper-throw-preview.gif"),3,delays);
            }finally{foreach(var image in flight)if(image!=null)image.Dispose();}
        }}finally{foreach(var image in phases)if(image!=null)image.Dispose();foreach(var image in previews)if(image!=null)image.Dispose();}
    }
    static bool Skin(Color c) { return c.A==255&&(c.ToArgb()==P[5].ToArgb()||c.ToArgb()==P[6].ToArgb()); }
    static int[][] Components(Bitmap b,bool skinOnly=false) {
        var seen=new bool[b.Width*b.Height];var parts=new int[b.Width*b.Height][];int partCount=0;
        int[] dx={-1,1,0,0},dy={0,0,-1,1};
        for(int y=0;y<b.Height;y++)for(int x=0;x<b.Width;x++) {
            int start=y*b.Width+x;Color col=b.GetPixel(x,y);
            if(seen[start]||col.A==0||(skinOnly&&!Skin(col)))continue;
            var q=new int[b.Width*b.Height];int head=0,tail=1;q[0]=start;seen[start]=true;
            while(head<tail) {
                int cell=q[head++],cx=cell%b.Width,cy=cell/b.Width;
                for(int k=0;k<4;k++) {
                    int xx=cx+dx[k],yy=cy+dy[k];if(xx<0||xx>=b.Width||yy<0||yy>=b.Height)continue;
                    int next=yy*b.Width+xx;Color c=b.GetPixel(xx,yy);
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
                CleanCutEdges(original,body,rest,selected);
                if(d==3)RepairBackBody(original,body);
                RefineBodyContours(body,d);
                ValidateConnected(body,"body-"+Dirs[d]);
                Grid(body,Path.Combine(source,"body-"+Dirs[d]+".grid.txt"));
                Grid(rest,Path.Combine(source,"arm-"+Dirs[d]+"-idle.grid.txt"));
                for(int phase=0;phase<Phases.Length;phase++) {
                    string grid=Path.Combine(source,"arm-"+Dirs[d]+"-"+Phases[phase]+".grid.txt");
                    using(var arm=Sleeve(d,phase)) {
                        ValidateConnected(arm,Dirs[d]+"-"+Phases[phase]);Grid(arm,grid);
                    }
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
    public static void Export(string spriteRoot,string root,bool rebuild,bool rebuildBody,bool rebuildArms,bool detailedPreviews) {
        string[] folders={"source","bodies","body-fill","body-outline","joint-mask","arms","arm-fill","arm-outline","arms-front","arms-back","combined"};foreach(string f in folders)Directory.CreateDirectory(Path.Combine(root,f));
        if(rebuild||!File.Exists(Path.Combine(root,"source","body-down.grid.txt")))MakeSources(spriteRoot,root);
        if(rebuildBody&&!rebuild)for(int d=0;d<4;d++)using(var body=ReadGrid(Path.Combine(root,"source","body-"+Dirs[d]+".grid.txt"))) {
            RefineBodyContours(body,d);ValidateConnected(body,"body-"+Dirs[d]);Grid(body,Path.Combine(root,"source","body-"+Dirs[d]+".grid.txt"));
        }
        for(int d=0;d<4;d++) {
            for(int phase=0;phase<Phases.Length;phase++) {
                string grid=Path.Combine(root,"source","arm-"+Dirs[d]+"-"+Phases[phase]+".grid.txt");
                if(rebuildArms||!File.Exists(grid)) {
                    using(var arm=Sleeve(d,phase))Grid(arm,grid);
                }
            }
        }
        EnsurePaintSources(spriteRoot,root,rebuild||rebuildBody,rebuild||rebuildArms);
        var sheet=Canvas(SheetColumns*64,256);var armSheet=Canvas(SheetColumns*64,256);var bodies=Canvas(256,64);
        var bodyLines=Canvas(256,64);var armLines=Canvas(256,256);var board=Canvas(216,288);
        using(Graphics g=Graphics.FromImage(board))g.Clear(Color.FromArgb(66,70,84));
        var previews=new Bitmap[Phases.Length];for(int i=0;i<Phases.Length;i++){previews[i]=Canvas(240,240);using(Graphics g=Graphics.FromImage(previews[i]))g.Clear(BG);}
        var releasePreview=Canvas(240,240);using(Graphics g=Graphics.FromImage(releasePreview))g.Clear(BG);
        int[] durations={90,90,120,700};
        using(var paper=Paper(root)) {
            Save(paper,Path.Combine(root,"paper-ball.png"));
            for(int d=0;d<4;d++)
            using(var bodyFill=ReadGrid(Path.Combine(root,"source","body-fill-"+Dirs[d]+".grid.txt")))
            using(var bodyOutline=ReadGrid(Path.Combine(root,"source","body-outline-"+Dirs[d]+".grid.txt")))
            using(var joint=ReadGrid(Path.Combine(root,"source","joint-"+Dirs[d]+".grid.txt")))
            using(var body=MergePaint(bodyFill,bodyOutline,"body-"+Dirs[d])) {
                ValidateConnected(body,"body-"+Dirs[d]);
                ValidateJointOwnership(body,joint,"body-"+Dirs[d]);
                Save(body,Path.Combine(root,"bodies",Dirs[d]+".png"));Place(bodies,body,d*64,0);
                Save(bodyFill,Path.Combine(root,"body-fill",Dirs[d]+".png"));Save(bodyOutline,Path.Combine(root,"body-outline",Dirs[d]+".png"));Save(joint,Path.Combine(root,"joint-mask",Dirs[d]+".png"));
                Grid(body,Path.Combine(root,"source","body-"+Dirs[d]+".grid.txt"));Place(bodyLines,bodyOutline,d*64,0);
                var dirPreview=new Bitmap[Phases.Length];
                for(int phase=0;phase<Phases.Length;phase++)
                using(var armFill=ReadGrid(Path.Combine(root,"source","arm-fill-"+Dirs[d]+"-"+Phases[phase]+".grid.txt")))
                using(var armOutline=ReadGrid(Path.Combine(root,"source","arm-outline-"+Dirs[d]+"-"+Phases[phase]+".grid.txt")))
                using(var arm=MergePaint(armFill,armOutline,Dirs[d]+"-"+Phases[phase]))
                using(var frontFill=(Bitmap)armFill.Clone())using(var frontOutline=(Bitmap)armOutline.Clone())
                using(var front=Canvas())using(var back=Canvas())using(var composed=Canvas()) {
                    if(!IsRestAt(phase)){ValidateConnected(arm,Dirs[d]+"-"+Phases[phase]+" arm");ValidateWrist(arm,Anchors[d],HandAt(d,phase),Dirs[d]+"-"+Phases[phase]);ValidateStraight(arm,d,phase);}
                    ApplyJointOwnership(frontFill,frontOutline,joint);
                    BlendShoulderSeam(body,frontFill,frontOutline,joint,d);
                    Place(front,frontFill,0,0);Place(front,frontOutline,0,0);
                    Place(composed,bodyFill,0,0);Place(composed,bodyOutline,0,0);Place(composed,frontFill,0,0);Place(composed,frontOutline,0,0);
                    ValidateConnected(composed,Dirs[d]+"-"+Phases[phase]+" composite");
                    ValidateShoulderFabric(composed,d,phase);
                    string name=Dirs[d]+"-"+Phases[phase]+".png";
                    Save(arm,Path.Combine(root,"arms",name));Save(front,Path.Combine(root,"arms-front",name));Save(back,Path.Combine(root,"arms-back",name));Save(composed,Path.Combine(root,"combined",name));
                    Save(frontFill,Path.Combine(root,"arm-fill",name));Save(frontOutline,Path.Combine(root,"arm-outline",name));
                    Grid(arm,Path.Combine(root,"source","arm-"+Dirs[d]+"-"+Phases[phase]+".grid.txt"));
                    int sx=phase*64,sy=d*64;
                    Place(sheet,composed,sx,sy);Place(armSheet,arm,sx,sy);Place(armLines,frontOutline,sx,sy);
                    if(phase==ReleaseFrames[d]){Place(board,body,4,d*72+4);Place(board,arm,76,d*72+4);Place(board,composed,148,d*72+4);}
                    var scene=Canvas(112,112);using(Graphics g=Graphics.FromImage(scene))g.Clear(BG);Place(scene,composed,24,24);
                    dirPreview[phase]=scene;Place(previews[phase],scene,4+(d%2)*120,4+(d/2)*120);
                    if(phase==ReleaseFrames[d])Place(releasePreview,scene,4+(d%2)*120,4+(d/2)*120);
                }
                if(detailedPreviews)Gif(dirPreview,Path.Combine(root,"attack-"+Dirs[d]+".gif"),4,durations);foreach(var b in dirPreview)b.Dispose();
            }
        }
        Save(sheet,Path.Combine(root,"attack-sheet.png"));Save(armSheet,Path.Combine(root,"arm-sheet.png"));Save(bodies,Path.Combine(root,"body-sheet.png"));
        Save(bodyLines,Path.Combine(root,"body-outline-sheet.png"));Save(armLines,Path.Combine(root,"arm-outline-sheet.png"));
        using(var s=Scale(sheet,4))Save(s,Path.Combine(root,"attack-sheet-4x.png"));
        if(detailedPreviews)using(var s=Scale(armSheet,4))Save(s,Path.Combine(root,"arm-sheet-4x.png"));
        using(var s=Scale(board,4))Save(s,Path.Combine(root,"layers-preview.png"));
        Gif(previews,Path.Combine(root,"attack-preview.gif"),3,durations);
        ExportPaper(spriteRoot,root);
        if(detailedPreviews)using(var s=Scale(releasePreview,3))Save(s,Path.Combine(root,"attack-release-preview.png"));
        foreach(var b in previews)b.Dispose();releasePreview.Dispose();sheet.Dispose();armSheet.Dispose();bodies.Dispose();bodyLines.Dispose();armLines.Dispose();board.Dispose();
    }
}
'@
$attackSpriteRoot = Split-Path -Parent $PSScriptRoot
[BoogiAttackV1]::Export($attackSpriteRoot, $PSScriptRoot, $RebuildSources.IsPresent, $RebuildBodySources.IsPresent, $RebuildArmSources.IsPresent, $DetailedPreviews.IsPresent)
$attackDirections = @('down','left','right','up')
$attackAnchors = @(@(40,44),@(34,40),@(30,40),@(21,39))
$attackStates = @('drop-start','drop-mid','drop-end','idle')
$attackRotationSigns = @(1,-1,1,-1)
$attackAnimations = [ordered]@{}
for ($attackDirectionIndex=0; $attackDirectionIndex -lt 4; $attackDirectionIndex++) {
    $attackDirection = $attackDirections[$attackDirectionIndex]
    $attackReleaseFrame = [BoogiAttackV1]::ReleaseAt($attackDirectionIndex)
    $attackMuzzle = [BoogiAttackV1]::MuzzleAt($attackDirectionIndex)
    $attackAnimations[$attackDirection] = [ordered]@{
        body="bodies/$attackDirection.png"; shoulder=$attackAnchors[$attackDirectionIndex]; muzzle=@($attackMuzzle.X,$attackMuzzle.Y)
        bodyFill="body-fill/$attackDirection.png"; bodyOutline="body-outline/$attackDirection.png"; jointMask="joint-mask/$attackDirection.png"
        releaseFrame=$attackReleaseFrame; releasePhase=$attackStates[$attackReleaseFrame]; rotationSign=$attackRotationSigns[$attackDirectionIndex]
        startAngleDegrees=[BoogiAttackV1]::StartAt($attackDirectionIndex); armLengthPx=[BoogiAttackV1]::LengthAt($attackDirectionIndex)
        shoulderWidthPx=[BoogiAttackV1]::WidthAt($attackDirectionIndex); cuffWidthPx=[BoogiAttackV1]::CuffAt($attackDirectionIndex)
        frames=@($attackStates | ForEach-Object {
            $attackPhaseIndex = [Array]::IndexOf($attackStates, $_)
            $attackHand = [BoogiAttackV1]::HandAt($attackDirectionIndex, $attackPhaseIndex)
            $attackSheetX = $attackPhaseIndex * 64
            $attackSheetY = $attackDirectionIndex * 64
            $attackRotation = [BoogiAttackV1]::RotationAt($attackDirectionIndex,$attackPhaseIndex)
            $attackAxisAngle = if ([BoogiAttackV1]::IsRestAt($attackPhaseIndex)) { $null } else { [BoogiAttackV1]::StartAt($attackDirectionIndex)+$attackRotation }
            [ordered]@{state=$_;rotationDegrees=$attackRotation;axisAngleDegrees=$attackAxisAngle;hand=@($attackHand.X,$attackHand.Y);rect=[ordered]@{x=$attackSheetX;y=[int]$attackSheetY;width=64;height=64};armFill="arm-fill/$attackDirection-$_.png";armOutline="arm-outline/$attackDirection-$_.png";front="arms-front/$attackDirection-$_.png";back="arms-back/$attackDirection-$_.png";combined="combined/$attackDirection-$_.png"}
        })
    }
}
[ordered]@{schemaVersion=7;motion='four-frame-downstroke';frameWidth=64;frameHeight=64;columns=4;rows=4;framesPerDirection=4;rowsPerDirection=1;idleFrame=3;rotationDegrees=90;forwardStepDegrees=45;frameSequence=@(0,1,2,3);renderOrder=@('bodyFill','bodyOutline','armFill','armOutline','projectile');compatibilityRenderOrder=@('backArm','body','frontArm','projectile');linework='independent-fill-and-outline';shoulderOwnership='body';bodyOutlineSheet='body-outline-sheet.png';armOutlineSheet='arm-outline-sheet.png';phases=$attackStates;attackDurationsMs=@(40,60,80,100);loop=$false;previewFrameSequence=@(0,1,2,3);previewDurationsMs=@(90,90,120,700);previewShowsProjectile=$false;projectile='paper-ball.png';projectileAtlas='paper-ball.json';animations=$attackAnimations} | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath (Join-Path $PSScriptRoot 'atlas.json') -Encoding utf8
