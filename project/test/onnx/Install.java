package kr.moa.cine;
import java.io.File;
class Install {
    public static void main(String[] args)throws Exception{
        JaKoPack.install(new File(args[0]),System.out::println,()->false);
    }
}
