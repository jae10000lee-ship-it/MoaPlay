package kr.moa.cine;
// Source languages that may reach the online services. Everything else stays on the device.
final class Lang {
    static boolean online(String code){return "ja".equals(code)||"en".equals(code)||"zh".equals(code);}
    // Scene translation and the segment cache need a Korean target. "auto" is resolved per recognized window.
    static boolean scene(String source,String target){return "ko".equals(target)&&(online(source)||"auto".equals(source));}
    // Rows restored from an auto-detect job carry no language. Kana is always Japanese.
    static String guess(String text){
        if(text.matches("(?s).*[ぁ-ヿ].*"))return "ja";
        if(text.matches("(?s).*[가-힣].*"))return "ko";
        return text.matches("(?s).*\\p{IsHan}.*")?"zh":"en";
    }
    static String input(String code,String text){
        if("ja".equals(code))return Japanese.translationInput(text);
        String s=text.replaceAll("\\s+"," ").trim();
        return s.matches("(?s).*[\\p{L}\\p{N}].*")?s:"";
    }
    static String deepl(String code){return code.toUpperCase(java.util.Locale.ROOT);}
    static String english(String code){return "en".equals(code)?"English":"zh".equals(code)?"Chinese":"Japanese";}
    static String korean(String code){return "en".equals(code)?"영어":"zh".equals(code)?"중국어":"일본어";}
    // Japanese keeps the 1.9.9 cache key, so existing subtitles stay reusable. Other sources never share it.
    static String media(String key,String source){return "ja".equals(source)?key:key+"-"+source;}
}
