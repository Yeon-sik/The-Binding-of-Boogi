param()
$ErrorActionPreference='Stop'
Add-Type -TypeDefinition @'
using System;
using System.IO;
public static class AuthorConceptChickenWalkV2 {
    sealed class G {
        public char[,] A=new char[64,64];
        public G(){for(int y=0;y<64;y++)for(int x=0;x<64;x++)A[x,y]='.';}
        public void Dot(int x,int y,char c){if(x<3||x>60||y<3||y>60)throw new Exception("Outside safe canvas "+x+","+y);A[x,y]=c;}
        public void Stamp(int x,int y,params string[] rows){for(int j=0;j<rows.Length;j++)for(int i=0;i<rows[j].Length;i++)if(rows[j][i]!='.')Dot(x+i,y+j,rows[j][i]);}
        public void Paint(int x,int y,params string[] rows){for(int j=0;j<rows.Length;j++)for(int i=0;i<rows[j].Length;i++)if(rows[j][i]!='.'&&"pulgomt".IndexOf(A[x+i,y+j])>=0)Dot(x+i,y+j,rows[j][i]);}
        public void Rows(int y,int[] spans){for(int j=0;j<spans.Length/2;j++){int left=spans[j*2],right=spans[j*2+1];for(int x=left;x<=right;x++)Dot(x,y+j,x-left<2?'u':right-x<2?'g':right-x<3?'l':'p');}}
        public void Over(G p,int dy=0){for(int y=0;y<64;y++)for(int x=0;x<64;x++)if(p.A[x,y]!='.')Dot(x,y+dy,p.A[x,y]);}
        public G Mirror(){var g=new G();for(int y=0;y<64;y++)for(int x=1;x<64;x++)if(A[x,y]!='.')g.Dot(64-x,y,A[x,y]);return g;}
        public void Line(int ax,int ay,int bx,int by,int width,char c){int n=Math.Max(Math.Abs(bx-ax),Math.Abs(by-ay));for(int i=0;i<=n;i++){int x=n==0?ax:ax+(int)Math.Round((bx-ax)*i/(double)n),y=n==0?ay:ay+(int)Math.Round((by-ay)*i/(double)n);for(int j=0;j<width;j++)for(int k=0;k<width;k++)Dot(x+k-width/2,y+j-width/2,c);}}
        public void Contour(){var b=(char[,])A.Clone();for(int y=1;y<63;y++)for(int x=1;x<63;x++)if(b[x,y]!='.'&&(b[x-1,y]=='.'||b[x+1,y]=='.'||b[x,y-1]=='.'||b[x,y+1]=='.'))A[x,y]='K';}
        public void Save(string path){var lines=new string[64];for(int y=0;y<64;y++){var row=new char[64];for(int x=0;x<64;x++)row[x]=A[x,y];lines[y]=new string(row);}File.WriteAllLines(path,lines);}
    }
    sealed class Parts {public G Body=new G(),Head=new G();}
    static G Read(string path){var rows=File.ReadAllLines(path);if(rows.Length!=64)throw new Exception("Expected64 rows");var g=new G();for(int y=0;y<64;y++){if(rows[y].Length!=64)throw new Exception("Expected64 columns");for(int x=0;x<64;x++)g.A[x,y]=rows[y][x];}return g;}
    static Parts Front(G source){var p=new Parts();for(int y=0;y<50;y++)for(int x=0;x<64;x++)if(source.A[x,y]!='.'){
        if(y<=31&&x>=24)p.Head.Dot(x,y,source.A[x,y]);else p.Body.Dot(x,y,source.A[x,y]);
    }return p;}
    static void Orb(G g,int x,int y){g.Stamp(x,y,"..KK...",".KHHK..","KHBKSK.","KHSKSSK","KSKKSSK","KSKSSK.",".KSSSK.","..KSK..","..KSK..","..KSK..");}
    static void FoldedProfileWing(G g){
        // Shoulder at the front/top; folded feathers sweep back/down, not a closed paw-shaped oval.
        // One short inner overlap separates the two staggered primary-feather ends.
        g.Stamp(25,36,
            ".....NNppl.",
            "...NNuuuppg",
            "..NuppppplN",
            ".NuppppplN.",
            "NppppNplN..",
            "NpppNplN...",
            ".NlNpNN....",
            "..NNN......");
    }
    static Parts Profile(G source,bool sewn){
        var p=new Parts();
        p.Body.Rows(32,new[]{29,35,27,37,25,39,24,40,23,41,22,42,22,42,22,42,22,42,22,42,23,41,23,41,24,40,25,39,26,38,27,37,28,36,29,35});
        p.Body.Paint(25,43,"llllpppppppllll","llpppppppppplll",".llpppplppplll.","..lllppplllll..","...gglppplgg...","....gglgggg....");
        p.Body.Paint(29,38,".uuup..","uuFFup.","uuFuuup",".uuuupp","..uuppp","...pppp");
        p.Body.Paint(25,39,"tt..","oot.","oooot",".oot.","..t..");
        FoldedProfileWing(p.Body);
        p.Body.Stamp(31,42,"..R..","..rR.",".rR..","RrR..","R....");
        p.Body.Stamp(34,33,".KKK.","KSHSK",".KNHK","..KSK","..KK.");
        Orb(p.Body,45,24);
        // The upper wing drops from the shoulder before the forewing turns up to the grip.
        // This native V-shaped bend replaces the long straight diagonal arm.
        p.Body.Stamp(37,33,
            "..........KKK..",
            ".........KuupK.",
            ".........KuppK.",
            "..NupN...KuplK.",
            "...NupN..KuplK.",
            "....NuplppplK..",
            "....NuppppplK..",
            ".....NpllplK...",
            "......NplgK....",
            ".......KKK.....");
        var h=p.Head;
        h.Rows(13,new[]{36,41,35,42,34,43,34,44,34,44,34,44,34,44,35,44,35,43,35,43,35,42,34,42,34,41,33,41,33,40,32,40,32,39,31,38,30,38});
        for(int y=7;y<=12;y++)for(int x=25;x<=40;x++)if(source.A[x,y]!='.')h.Dot(x+6,y,source.A[x,y]);
        h.Paint(36,14,".oo.","ooo.","o...");
        h.Stamp(38,16,sewn?new[]{"RgggR","gRgrg","ggrgg","grgRg","Rgggr"}:new[]{"gKKKg","KFFFK","KFFRK","KFFFK","gKKKg"});
        h.Stamp(37,22,"..mK.",".mKKm","mKFKK","mKKFm",".mFKm","..mm.");
        h.Stamp(36,27,"rR","rr",".R");h.Stamp(34,29,"R.","rR");
        return p;
    }
    static Parts Back(G source){
        var f=Front(source);var p=new Parts();p.Body=f.Body.Mirror();var shape=f.Head.Mirror();
        for(int y=0;y<=31;y++){
            int left=64,right=-1;for(int x=0;x<64;x++)if(shape.A[x,y]!='.'){left=Math.Min(left,x);right=Math.Max(right,x);}
            for(int x=left;x<=right;x++)if(shape.A[x,y]!='.')p.Head.Dot(x,y,y<13?shape.A[x,y]:x-left<2?'u':right-x<2?'g':right-x<3?'l':'p');
        }
        p.Head.Paint(29,16,"..ll...",".lppp..","lpppp..",".pppp..","..ppp..");
        p.Head.Paint(27,21,".llp","lppp",".ppp");
        // Rear skull rounds into a narrow nape earlier than the hanging frontal jaw.
        for(int y=22;y<=31;y++)for(int x=24;x<=40;x++)p.Head.A[x,y]='.';
        p.Head.Rows(22,new[]{27,38,27,37,28,36,29,35,29,35,29,35,29,35,29,35,29,35,28,36});
        p.Head.Paint(30,24,".ot","too",".o.");
        p.Head.Stamp(31,27,"R.","rR",".R");
        // A short back collar replaces the front bow without erasing feather volume.
        for(int y=33;y<=39;y++)for(int x=28;x<=38;x++)if(p.Body.A[x,y]!='.'&&"KNSHB".IndexOf(p.Body.A[x,y])>=0)p.Body.A[x,y]='p';
        p.Body.Stamp(28,33,"KKKKKKKKK","KSSSSSSSK",".KKKKKKK.");
        p.Body.Paint(28,38,"..ll..ll..",".lppplppl.","lpppplpppl",".ppplpppp.","..llpppl..","...lggl...");
        return p;
    }
    static void Leg(G g,int hx,int bodyY,int kneeX,int footX,int floor,bool near){
        int kneeY=53+bodyY;
        g.Line(hx,49+bodyY,kneeX,kneeY,3,'K');g.Line(kneeX,kneeY,footX,floor-2,3,'K');
        g.Line(hx,49+bodyY,kneeX,kneeY,1,near?'H':'S');g.Line(kneeX,kneeY,footX,floor-2,1,'S');
        if(floor==58)g.Stamp(footX-3,56,".KKSKK.","KSSSSSK","KK.K.KK");
        else g.Stamp(footX-2,floor-2,".KKK.","KSSSK",".KKK.");
        if(near&&g.A[footX,floor-1]=='S')g.Dot(footX,floor-1,'H');
    }
    static void ProfileLeg(G g,int hipX,int bob,int hockX,int hockY,int footX,int floor,bool near){
        g.Line(hipX,48+bob,hockX,hockY,3,'K');g.Line(hockX,hockY,footX,floor-2,3,'K');
        g.Line(hipX,48+bob,hockX,hockY,1,near?'H':'S');g.Line(hockX,hockY,footX,floor-2,1,'S');
        if(floor==58)g.Stamp(footX-1,floor-2,".KK..","KSSKK","KKKKK");
        else g.Stamp(footX-1,floor-2,".KK.","KSSK",".KK.");
        if(near&&g.A[footX+1,floor-1]=='S')g.Dot(footX+1,floor-1,'H');
    }
    static G HeadPose(Parts p,int bob,int forward){
        var g=new G();for(int y=3;y<=31+bob;y++){
            double blend=y<=28?0:Math.Min(1,(y-28)/3.0);
            int sy=y-(int)Math.Round(bob*blend,MidpointRounding.AwayFromZero);
            int dx=(int)Math.Round(forward*(1-blend),MidpointRounding.AwayFromZero);
            if(sy>31)continue;
            for(int x=3;x<61;x++){int sx=x-dx;if(sx>=0&&sx<64&&p.Head.A[sx,sy]!='.')g.Dot(x,y,p.Head.A[sx,sy]);}
        }return g;
    }
    static G Pose(Parts p,bool profile,bool rear,int frame){
        bool idle=frame<0;int bob=idle?0:new[]{0,1,0,1}[frame];var g=new G();
        if(profile){
            int[,] far={{30,52,29,56},{32,51,33,55},{29,53,34,58},{30,53,32,58}};
            int[,] near={{32,53,37,58},{31,53,34,58},{32,52,31,56},{34,51,35,55}};
            ProfileLeg(g,31,bob,idle?29:far[frame,0],idle?53:far[frame,1],idle?30:far[frame,2],idle?58:far[frame,3],false);
            ProfileLeg(g,34,bob,idle?32:near[frame,0],idle?53:near[frame,1],idle?36:near[frame,2],idle?58:near[frame,3],true);
        }else{
            int[,] left={{27,58},{28,58},{29,56},{29,55}},right={{37,56},{35,55},{36,58},{36,58}};
            Leg(g,28,bob,28,idle?28:left[frame,0],idle?58:left[frame,1],!rear);
            Leg(g,36,bob,36,idle?36:right[frame,0],idle?58:right[frame,1],rear);
        }
        g.Over(p.Body,bob);g.Over(HeadPose(p,bob,idle||!profile?0:new[]{1,0,1,0}[frame]));
        int[] hips=profile?new[]{31,34}:new[]{28,36};
        foreach(int x in hips)for(int y=49+bob;y<=50+bob;y++)if(g.A[x,y]!='.'&&g.A[x,y+1]!='.')g.Dot(x,y,'S');
        g.Contour();return g;
    }
    public static void Build(string root){
        var source=Read(Path.Combine(root,"identity-front.grid.txt"));var front=Front(source);var right=Profile(source,false);var left=Profile(source,true);var up=Back(source);
        string[] dirs={"front","left","right","up"};
        for(int d=0;d<4;d++){
            var p=d==0?front:d==1?left:d==2?right:up;
            G idle=d==0?source:Pose(p,d==1||d==2,d==3,-1);if(d==1)idle=idle.Mirror();idle.Contour();idle.Save(Path.Combine(root,"idle-"+dirs[d]+".grid.txt"));
            for(int f=0;f<4;f++){var g=Pose(p,d==1||d==2,d==3,f);if(d==1)g=g.Mirror();g.Save(Path.Combine(root,dirs[d]+"-"+f+".grid.txt"));}
        }
        Console.WriteLine("Authored4 native idles and16 native walk frames from the restored narrow-headed chicken.");
    }
}
'@
[AuthorConceptChickenWalkV2]::Build($PSScriptRoot)
