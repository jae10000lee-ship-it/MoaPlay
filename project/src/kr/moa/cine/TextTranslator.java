package kr.moa.cine;
interface TextTranslator extends AutoCloseable {
    String translate(String language,String sentence) throws Exception;
    default long setupMillis(){return 0;}
    void close();
}
