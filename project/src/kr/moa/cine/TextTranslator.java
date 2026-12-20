package kr.moa.cine;
interface TextTranslator extends AutoCloseable {
    String translate(String language,String sentence) throws Exception;
    default String translate(String lang,String text,String context)throws Exception{return translate(lang,text);}
    default int capacity(){return 1;}
    default String providerName(){return "";}
    default String problem(){return reason();}
    String RULE="Keep [1], [2], etc. exactly once each, one translation per line in input order. ";
    static String frame(java.util.List<String> texts){
        StringBuilder b=new StringBuilder();
        int i=0;for(String s:texts)b.append('[').append(++i).append("] ").append(s.replaceAll("[\\r\\n]+"," ")).append('\n');
        return b.toString().trim();
    }
    static String[] parse(String result,int count){
        if(result==null)return null;
        String[] lines=result.trim().split("\\s*\\n\\s*");
        if(lines.length!=count)return null;
        for(int i=0;i<count;i++){
            String tag="["+(i+1)+"]";
            if(!lines[i].startsWith(tag))return null;
            String t=lines[i].substring(tag.length()).trim();
            if(t.isEmpty()||t.matches(".*\\[[0-9]+\\].*")||!t.matches(".*[가-힣].*"))return null;
            lines[i]=t;
        }
        return lines;
    }
    default String[] batch(java.util.List<String> texts,String ctx)throws Exception{
        return parse(translate("ja",frame(texts),ctx),texts.size());
    }
    default String reason(){return "ok";}
    default long setupMillis(){return 0;}
    void close();
}
