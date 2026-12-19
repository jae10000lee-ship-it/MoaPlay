package kr.moa.cine;
interface TextTranslator extends AutoCloseable {
    String translate(String language,String sentence) throws Exception;
    default String translate(String lang,String text,String context)throws Exception{return translate(lang,text);}
    default String reason(){return "ok";}
    default long setupMillis(){return 0;}
    void close();
}
