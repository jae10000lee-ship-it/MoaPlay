package kr.moa.cine;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;
import static android.view.ViewGroup.LayoutParams.*;
import static android.view.Gravity.*;

abstract class Ui extends Activity {
    static final int BG=0xff0c111b,CARD=0xff17202e,SURF=0xff222e40,EDGE=0xff2a3849,FG=0xfff4f5ff,
        SUB=0xffa6afc6,DIM=0xff838ea7,ACC=0xffff8971,LIT=0xffffb09c,MINT=0xff79e2ce;
    int d(float n){return Math.round(getResources().getDisplayMetrics().density*n);}
    int space(int v){return v<0?v:d(v);}
    void pad(View v,int h,int t,int b){v.setPadding(d(h),d(t),d(h),d(b));}
    LinearLayout row(){LinearLayout x=new LinearLayout(this);x.setOrientation(LinearLayout.HORIZONTAL);x.setGravity(CENTER_VERTICAL);return x;}
    LinearLayout col(){LinearLayout x=new LinearLayout(this);x.setOrientation(LinearLayout.VERTICAL);return x;}
    <V extends View> V put(LinearLayout l,V v,int w,int h,float weight){
        l.addView(v,new LinearLayout.LayoutParams(space(w),space(h),weight));return v;
    }
    <V extends View> V put(LinearLayout l,V v,int w,int h){return put(l,v,w,h,0);}
    void gap(LinearLayout l,int n){put(l,new Space(this),n,n);}
    void push(LinearLayout l){put(l,new Space(this),0,0,1);}
    <V extends View> V layer(FrameLayout f,V v,int w,int h,int g){
        f.addView(v,new FrameLayout.LayoutParams(space(w),space(h),g));return v;
    }
    void margins(View v,int x,int y,int r,int b){
        ViewGroup.MarginLayoutParams p=(ViewGroup.MarginLayoutParams)v.getLayoutParams();p.setMargins(d(x),d(y),d(r),d(b));v.setLayoutParams(p);
    }
    TextView txt(String t,int size,int color,boolean bold){
        TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);v.setGravity(CENTER_VERTICAL);
        v.setIncludeFontPadding(false);v.setLineSpacing(d(3),1);v.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
        return v;
    }
    TextView one(String t,int size,int color,boolean bold){
        TextView v=txt(t,size,color,bold);v.setSingleLine(true);v.setEllipsize(TextUtils.TruncateAt.END);return v;
    }
    GradientDrawable box(int color,int rad){GradientDrawable x=new GradientDrawable();x.setColor(color);x.setCornerRadius(d(rad));return x;}
    GradientDrawable grad(int a,int b,int rad){
        GradientDrawable x=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{a,b});x.setCornerRadius(d(rad));return x;
    }
    void tap(View v,Drawable bg,int rad,Runnable run){
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x2effffff),bg,box(Color.WHITE,rad)));
        v.setOnClickListener(q->run.run());v.setFocusable(true);
    }
    TextView btn(String t,int size,int fg,int bg,int rad,Runnable run){
        TextView v=one(t,size,fg,true);v.setGravity(CENTER);pad(v,8,0,0);tap(v,box(bg,rad),rad,run);return v;
    }
    TextView primary(String t,Runnable run){
        TextView v=btn(t,16,0xff23181d,ACC,15,run);tap(v,grad(0xffffac87,0xffff836e,15),15,run);return v;
    }
    Glyph glyph(String symbol,int color,int size,String desc,Runnable run){
        Glyph g=new Glyph(this,symbol,color,size);
        g.setContentDescription(desc);if(run!=null)tap(g,null,40,run);
        return g;
    }
    static class Glyph extends View {
        String symbol;int color;float size;
        Glyph(Context c,String s,int color,int size){super(c);symbol=s;this.color=color;this.size=size*c.getResources().getDisplayMetrics().density;}
        void change(String s,int col){if(!symbol.equals(s)||color!=col){symbol=s;color=col;invalidate();}}
        void line(Canvas c,Paint p,float... points){
            Path q=new Path();q.moveTo(points[0],points[1]);for(int i=2;i<points.length;i+=2)q.lineTo(points[i],points[i+1]);c.drawPath(q,p);
        }
        protected void onDraw(Canvas c){
            float k=Math.min(Math.min(getWidth(),getHeight()),size)/24f;
            c.translate(getWidth()/2f-k*12,getHeight()/2f-k*12);c.scale(k,k);
            Paint p=new Paint(3);p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.85f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            switch(symbol){
            case "back":line(c,p,15,5,8,12,15,19);break;
            case "next":line(c,p,9,6,15,12,9,18);break;
            case "more":p.setStyle(Paint.Style.FILL);for(int y=5;y<21;y+=7)c.drawCircle(12,y,1.7f,p);break;
            case "close":line(c,p,6,6,18,18);line(c,p,18,6,6,18);break;
            case "folder":line(c,p,2,7,2,5,9,5,11,7,22,7,22,19,2,19,2,7);line(c,p,3,10,21,10);break;
            case "info":c.drawCircle(12,12,9,p);line(c,p,12,11,12,16);c.drawPoint(12,7.5f,p);break;
            case "play":p.setStyle(Paint.Style.FILL_AND_STROKE);line(c,p,6,4,20,12,6,20,6,4);break;
            case "pause":p.setStyle(Paint.Style.FILL);c.drawRoundRect(5,3,10,21,1,1,p);c.drawRoundRect(14,3,19,21,1,1,p);break;
            case "lock":c.drawRoundRect(5,10,19,21,3,3,p);c.drawArc(8,3,16,16,180,180,false,p);line(c,p,12,15,12,16);break;
            case "prev10":case "next10":
                boolean left=symbol.startsWith("p");
                c.save();if(left)c.scale(-1,1,12,12);c.drawArc(3,4,21,22,-69,302,false,p);line(c,p,16,1,16,5,12,6);c.restore();
                p.setStyle(Paint.Style.FILL);p.setTextSize(9);p.setFakeBoldText(true);p.setTextAlign(Paint.Align.CENTER);c.drawText("10",12,16,p);break;
            case "full":line(c,p,4,9,4,5,9,5);line(c,p,15,5,20,5,20,9);line(c,p,4,15,4,19,9,19);line(c,p,15,19,20,19,20,15);break;
            case "exit":line(c,p,4,9,9,9,9,4);line(c,p,15,4,15,9,20,9);line(c,p,4,15,9,15,9,20);line(c,p,15,20,15,15,20,15);break;
            case "sub":c.drawRoundRect(2,4,22,20,3,3,p);line(c,p,6,12,9,12);line(c,p,13,12,18,12);line(c,p,6,16,13,16);line(c,p,17,16,18,16);break;
            case "clock":c.drawCircle(12,12,9,p);line(c,p,12,7,12,12,16,14);break;
            case "pen":line(c,p,4,16,16,4,20,8,8,20,4,20,4,16);line(c,p,14,6,18,10);break;
            case "save":line(c,p,12,3,12,15);line(c,p,7,10,12,15,17,10);line(c,p,4,16,4,20,20,20,20,16);break;
            case "tune":line(c,p,3,7,6,7);line(c,p,12,7,21,7);c.drawCircle(9,7,3,p);line(c,p,3,17,12,17);line(c,p,18,17,21,17);c.drawCircle(15,17,3,p);break;
            case "wave":for(int i=0;i<5;i++){float v=new float[]{3,7,4,9,3}[i];c.drawLine(3+i*4.5f,12-v,3+i*4.5f,12+v,p);}break;
            case "spark":line(c,p,10,3,12.5f,10,19,12.5f,12.5f,15,10,22,7.5f,15,1,12.5f,7.5f,10,10,3);line(c,p,19,2,19,7);line(c,p,16.5f,4.5f,21.5f,4.5f);break;
            case "repeat":line(c,p,3,11,3,6,20,6,17,3);line(c,p,21,13,21,18,4,18,7,21);break;
            case "fit":c.drawRoundRect(2,5,22,19,2,2,p);line(c,p,6,9,6,15);line(c,p,18,9,18,15);break;
            }
        }
    }
    void toast(String text){Toast.makeText(this,text,Toast.LENGTH_SHORT).show();}
    int sheets;   // open settings, so changes can take effect once they are closed
    class Sheet {
        final Dialog dia;
        final LinearLayout body;
        Sheet(String title){
            dia=new Dialog(Ui.this,android.R.style.Theme_Material_Dialog_NoActionBar);
            dia.requestWindowFeature(Window.FEATURE_NO_TITLE);
            ScrollView sv=new ScrollView(Ui.this);sv.setFillViewport(false);
            body=col();pad(body,20,13,22);sv.addView(body);
            LinearLayout hd=put(body,row(),MATCH_PARENT,48);
            put(hd,one(title,19,FG,true),0,MATCH_PARENT,1);
            put(hd,glyph("close",SUB,22,"닫기",dia::dismiss),44,44);
            gap(body,6);
            dia.setContentView(sv);dia.setCanceledOnTouchOutside(true);
            Window win=dia.getWindow();win.setBackgroundDrawable(box(CARD,23));win.setGravity(BOTTOM|CENTER_HORIZONTAL);win.setDimAmount(.58f);
        }
        void desc(String s){TextView msg=put(body,txt(s,14,SUB,false),MATCH_PARENT,WRAP_CONTENT);pad(msg,2,5,12);}
        void option(String name,boolean active,Runnable r){
            TextView b=btn(name,15,active?MINT:FG,active?0xff163533:SURF,12,()->{dia.dismiss();r.run();});
            pad(b,15,0,0);b.setGravity(CENTER_VERTICAL);put(body,b,MATCH_PARENT,49);gap(body,7);
        }
        void show(){
            sheets++;dia.setOnDismissListener(x->sheets--);
            dia.show();Window w=dia.getWindow();
            int width=Math.min(d(510),getResources().getDisplayMetrics().widthPixels-d(16));
            w.setLayout(width,WRAP_CONTENT);WindowManager.LayoutParams lp=w.getAttributes();lp.y=d(8);w.setAttributes(lp);
            if(android.os.Build.VERSION.SDK_INT>=30)w.setDecorFitsSystemWindows(true);
        }
    }
    void options(String name,String[] labels,int choice,java.util.function.IntConsumer action){
        Sheet sh=new Sheet(name);
        for(int i=0;i<labels.length;i++){final int n=i;sh.option(labels[i],choice==i,()->action.accept(n));}
        sh.show();
    }
    void confirm(String title,String text,String ok,Runnable doIt){
        Sheet sh=new Sheet(title);sh.desc(text);
        put(sh.body,primary(ok,()->{sh.dia.dismiss();doIt.run();}),MATCH_PARENT,51);sh.show();
    }
}
