package kr.moa.cine;
import android.content.Context;
import android.graphics.*;
import android.view.View;

// Full-bleed, resolution-independent artwork. The headline and actions remain native text.
final class Dusk extends View {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    Dusk(Context c){super(c);setMinimumHeight(Math.round(182*c.getResources().getDisplayMetrics().density));setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    void poly(Canvas c,int color,float... xy){
        Path path=new Path();path.moveTo(xy[0],xy[1]);
        for(int i=2;i<xy.length;i+=2)path.lineTo(xy[i],xy[i+1]);
        path.close();p.setColor(color);c.drawPath(path,p);
    }
    void line(Canvas c,int col,float w,float x,float y,float a,float b){
        p.setColor(col);p.setStrokeWidth(w);c.drawLine(x,y,a,b,p);
    }
    void rect(Canvas c,int col,float x,float y,float a,float b){
        p.setColor(col);c.drawRect(x,y,a,b,p);
    }
    protected void onDraw(Canvas c){
        float width=getWidth(),height=getHeight();
        if(width<=0||height<=0)return;
        c.save();c.scale(width/360,height/188);
        p.setShader(new LinearGradient(0,0,0,180,new int[]{0xff282e55,0xff83586e,0xffef856d,0xfffbc894},new float[]{0,.29f,.57f,.76f},Shader.TileMode.CLAMP));
        c.drawRect(0,0,360,188,p);p.setShader(null);
        p.setShader(new RadialGradient(277,71,77,0x99ff9374,0x00ffc496,Shader.TileMode.CLAMP));
        c.drawRect(175,0,360,175,p);p.setShader(null);
        c.save();c.translate(277,69);c.scale(1,188*width/(360*height));
        p.setColor(0xffffdfac);c.drawCircle(0,0,29,p);c.restore();
        for(int i=0;i<18;i++){
            float x=160+(i*71)%200,y=18+(i*37)%72;
            line(c,0x3affe2cf,.65f,x,y,x+9+i%5*6,y);
        }
        poly(c,0xff75536c,134,132,158,97,187,108,208,91,259,117,292,108,323,104,360,85,360,161,142,160);
        poly(c,0xff493c5d,110,128,168,109,196,96,215,83,227,70,232,69,235,70,239,69,253,85,275,101,318,118,360,121,360,170,110,170);
        poly(c,0xff69526b,235,70,239,69,253,85,275,101,318,118,255,110,236,88,241,99,225,113);
        poly(c,0xffffd6ba,208,88,227,70,232,69,235,70,239,69,253,85,265,94,246,84,249,91,237,80,233,85,230,78,222,89,222,82);
        poly(c,0xff272941,0,103,132,90,171,109,197,114,212,110,245,121,273,115,285,111,317,114,360,100,360,188,0,188);
        int ink=0xff181d31;
        // Riverfront at dusk, layers of windows and reflections.
        for(int i=0;i<30;i++){
            float x=136+i*8,y=115+(i*19)%11;
            rect(c,ink,x,y,x+7,137);
            if(i%3==0)rect(c,ink,x+2,y-3,x+4,y);
            for(int k=0;k<3;k++)if((i+k)%3!=0)rect(c,0x99ffc398,x+1+k*2,y+3,x+2+k*2,y+4);
        }
        rect(c,0xff30304b,0,133,360,188);
        for(int i=0;i<120;i++){
            float x=(i*73)%359,y=134+(i*11)%53;
            line(c,x>248&&x<307?0x5affb77d:0x294f95ac,.7f,x,y,x+(i*7)%12+2,y);
        }
        // Tiled roof silhouette.
        for(int i=0;i<4;i++){
            float x=327,y=79+i*11,w=12+i*2;
            rect(c,ink,x-w*.53f,y,x+w*.53f,y+13);
            poly(c,ink,x-w-2,y+1,x-w+3,y+1,x-2,y-6,x+2,y-6,x+w-3,y+1,x+w+2,y+1,x+w-2,y+4,x-w+2,y+4);
            for(int k=-1;k<=1;k++)rect(c,0xffe99971,x+k*4-1,y+5,x+k*4+1,y+8);
        }
        line(c,ink,1,327,55,327,76);
        for(int i=0;i<5;i++){p.setColor(ink);c.drawCircle(327,72-i*2.5f,2.2f-i*.31f,p);}
        // A commuter train on the near bridge.
        for(int i=0;i<6;i++){
            int x=42+i*54;
            p.setColor(0xff554961);c.drawRoundRect(x,143,x+53,155,2,2,p);
            rect(c,0xffdd745e,x,151,x+53,153);
            for(int j=0;j<7;j++)rect(c,0xffffd69e,x+3+j*7,146,x+8+j*7,150);
        }
        for(int i=0;i<5;i++){
            float x=100+i*72;
            rect(c,ink,x,131,x+1.4f,158);line(c,ink,.8f,x,131,x+11,131);line(c,ink,.8f,x,136,x+6,131);
            line(c,ink,1,x,158,x+7,179);line(c,ink,1,x+7,179,x+14,158);
            rect(c,ink,x+6,174,x+9,188);
        }
        line(c,ink,.6f,0,132,360,132);rect(c,ink,0,154,360,160);
        poly(c,ink,0,135,118,150,165,158,209,180,252,182,360,164,360,188,0,188);
        p.setShader(new LinearGradient(0,0,272,30,new int[]{0xff151c34,0xe1182038,0x00191b30},new float[]{0,.37f,1},Shader.TileMode.CLAMP));
        c.drawRect(0,0,360,188,p);p.setShader(null);c.restore();
    }
}
