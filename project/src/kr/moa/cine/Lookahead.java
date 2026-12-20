package kr.moa.cine;
final class Lookahead {
    static final long LIMIT_MS=30000;
    static boolean full(long edge,long clock){return edge-clock>=LIMIT_MS;}
}
