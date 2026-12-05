param()
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
$loginRefs=@([System.Drawing.Bitmap].Assembly.Location,[System.Drawing.Color].Assembly.Location,[System.Console].Assembly.Location)
foreach($loginDependency in [System.Drawing.Bitmap].Assembly.GetReferencedAssemblies()){$loginRefs += [System.Reflection.Assembly]::Load($loginDependency).Location}
$loginLayout=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'layout.json') -Raw | ConvertFrom-Json
$loginFont=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot $loginLayout.font.file))
$loginBackground=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot $loginLayout.background))
$loginPaper=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot $loginLayout.paperPatch.file))
Add-Type -ReferencedAssemblies $loginRefs -TypeDefinition @'
using System;
using System.IO;
using System.Drawing;
using System.Drawing.Imaging;
using System.Drawing.Text;
public static class RenderBoogiLoginV1 {
    static Bitmap canvas;
    static Font face;
    static StringFormat format;
    static readonly Color Ink=Color.FromArgb(34,39,57);
    static readonly Color Red=Color.FromArgb(111,42,62);
    static readonly Color Ivory=Color.FromArgb(255,237,216);
    static void Rect(int x,int y,int w,int h,Color color){for(int yy=y;yy<y+h;yy++)for(int xx=x;xx<x+w;xx++)canvas.SetPixel(xx,yy,color);}
    static void StepRect(int x,int y,int w,int h,Color color){Rect(x+3,y,w-6,h,color);Rect(x,y+3,w,h-6,color);}
    static Rectangle Text(string value,int x,int y,int scale,Color ink,bool centered=false,int available=440){
        using(var glyph=new Bitmap(280,32,PixelFormat.Format32bppArgb)){
            using(var g=Graphics.FromImage(glyph)){
                g.Clear(Color.Transparent);g.TextRenderingHint=TextRenderingHint.SingleBitPerPixelGridFit;
                using(var brush=new SolidBrush(ink))g.DrawString(value,face,brush,new PointF(2,0),format);
            }
            int left=glyph.Width,right=-1,top=glyph.Height,bottom=-1;
            for(int yy=0;yy<glyph.Height;yy++)for(int xx=0;xx<glyph.Width;xx++){
                var c=glyph.GetPixel(xx,yy);if(c.A==0)continue;if(c.A!=255)throw new InvalidDataException("Antialiased glyph");
                left=Math.Min(left,xx);right=Math.Max(right,xx);top=Math.Min(top,yy);bottom=Math.Max(bottom,yy);
            }
            if(right<left)throw new InvalidDataException("Empty text: "+value);
            int w=(right-left+1)*scale,h=(bottom-top+1)*scale;if(w>available)throw new InvalidDataException("Text does not fit: "+value);
            int start=centered?x-w/2:x;
            var bounds=new Rectangle(start,y,w,h);
            if(!new Rectangle(205,350,475,410).Contains(bounds))throw new InvalidDataException("Text leaves the paper: "+value);
            for(int yy=top;yy<=bottom;yy++)for(int xx=left;xx<=right;xx++){
                var c=glyph.GetPixel(xx,yy);if(c.A==0)continue;
                for(int oy=0;oy<scale;oy++)for(int ox=0;ox<scale;ox++)canvas.SetPixel(start+(xx-left)*scale+ox,y+(yy-top)*scale+oy,c);
            }
            Console.WriteLine(value+": "+bounds.X+","+bounds.Y+" "+w+"x"+h+"; exact"+scale+"px glyph blocks");
            return bounds;
        }
    }
    static void Field(int y,bool focused,string placeholder){
        var border=focused?Color.FromArgb(148,60,77):Color.FromArgb(101,78,65);
        StepRect(240,y+3,402,51,Color.FromArgb(151,119,97));
        StepRect(237,y,402,51,border);
        Rect(240,y+3,396,45,Color.FromArgb(205,179,147));
        Rect(243,y+6,390,3,Color.FromArgb(174,145,120));
        Rect(243,y+42,390,3,Color.FromArgb(222,198,166));
        Text(placeholder,255,y+9,3,Color.FromArgb(123,100,85),false,360);
        if(focused){Rect(237,y+9,3,12,Color.FromArgb(185,90,94));Rect(636,y+30,3,12,Color.FromArgb(185,90,94));}
    }
    static void Button(){
        StepRect(240,651,402,60,Color.FromArgb(142,106,88));
        StepRect(237,648,402,60,Color.FromArgb(62,31,45));
        StepRect(240,651,396,54,Red);
        Rect(243,651,390,3,Color.FromArgb(158,73,87));
        Rect(243,702,390,3,Color.FromArgb(77,30,47));
        string[] arrow={"...X...","...XX..","...XXX.","XXXXXXX","...XXX.","...XX..","...X..."};
        for(int y=0;y<arrow.Length;y++)for(int x=0;x<arrow[y].Length;x++)if(arrow[y][x]=='X')Rect(267+x*3,666+y*3,3,3,Ivory);
        Text("로그인",438,663,3,Ivory,true,300);
    }
    public static void Render(string root,string backgroundPath,string paperPath,string fontPath){
        using(var background=new Bitmap(backgroundPath))
        using(var patch=new Bitmap(paperPath))
        using(var collection=new PrivateFontCollection()){
            if(background.Width!=1672||background.Height!=941||patch.Width!=475||patch.Height!=410)throw new InvalidDataException("Unexpected template dimensions");
            collection.AddFontFile(fontPath);if(collection.Families.Length!=1||collection.Families[0].Name!="Galmuri11 Bold")throw new InvalidDataException("Wrong bitmap font");
            using(face=new Font(collection.Families[0],12,FontStyle.Regular,GraphicsUnit.Pixel))
            using(format=(StringFormat)StringFormat.GenericTypographic.Clone())
            using(canvas=new Bitmap(background)){
                format.FormatFlags=StringFormatFlags.NoClip|StringFormatFlags.MeasureTrailingSpaces;
                for(int y=0;y<patch.Height;y++)for(int x=0;x<patch.Width;x++)canvas.SetPixel(205+x,350+y,patch.GetPixel(x,y));
                Text("로그인",438,352,4,Ink,true,400);
                Rect(387,404,102,3,Color.FromArgb(125,54,64));
                Text("아이디",243,414,3,Ink);Field(459,true,"아이디 입력");
                Text("비밀번호",243,528,3,Ink);Field(573,false,"비밀번호 입력");
                Button();Text("회원가입",438,723,3,Red,true,400);
                int unchanged=0;
                for(int y=0;y<canvas.Height;y++)for(int x=0;x<canvas.Width;x++){
                    if(x>=205&&x<680&&y>=350&&y<760)continue;
                    if(canvas.GetPixel(x,y).ToArgb()!=background.GetPixel(x,y).ToArgb())throw new InvalidDataException("Backdrop changed outside login paper");unchanged++;
                }
                canvas.Save(Path.Combine(root,"login-v1.png"),ImageFormat.Png);
                Console.WriteLine("PASS:1672x941, real Galmuri11 Bold, binary-alpha glyphs, text bounds inside paper; "+unchanged+" backdrop pixels preserved.");
            }
        }
    }
}
'@
[RenderBoogiLoginV1]::Render($PSScriptRoot,$loginBackground,$loginPaper,$loginFont)
