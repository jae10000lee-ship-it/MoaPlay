package kr.moa.cine;

// Kept independent of Android so background transitions can be regression tested.
final class CaptionStatus {
    // -1 pauses, zero restores the connectivity constraint, otherwise respect system backoff.
    static long retryDelay(boolean paused,boolean network,int stops){
        if(paused||stops>=3)return -1;
        return network?0:stops>1?120000L:60000L;
    }
    static boolean trim(int level){
        // RUNNING_LOW..RUNNING_CRITICAL, COMPLETE or worse. UI_HIDDEN is 20.
        return level>=10&&level<=15||level>=80;
    }
    static boolean offerMobile(boolean pending,boolean running,boolean allowed,boolean offline,boolean metered){
        return pending&&!running&&!allowed&&!offline&&metered;
    }
    static String waitLabel(boolean offline,boolean metered,boolean allowed,boolean retry,int percent){
        String reason=offline?"오프라인":!allowed&&metered?"Wi-Fi 대기 중":retry?"재시도 대기 중":"다운로드 대기 중";
        return reason+" "+percent+"%";
    }
    static String counts(boolean failed,int direct,int backup,int original){
        return (failed?"중단":"완료")+" · ONNX "+direct+" · ML Kit "+backup+" · 원문 유지 "+original;
    }
}
