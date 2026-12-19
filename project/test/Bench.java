package kr.moa.cine;
public class Bench extends Recognize {
    public static void main(String[] args){
        for(int i=0;i<2;i++){
            long started=System.nanoTime();
            int code=new Bench().analyze(0,args[0],args[1],0,0,0,args.length>2);
            if(code!=0)throw new AssertionError(code);
            System.out.println("ms "+(System.nanoTime()-started)/1000000);
        }
    }
}
