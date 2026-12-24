package vesper.engine;

/** One render manager, sampled once per frame. Only sustained deferred work
 * plus missed frame targets can reduce the ordinary FIFO allowance. */
final class JoinPressure {
    private final long period;
    private long last, sequence;
    private int score;
    private boolean restricted;

    JoinPressure(int fps) {
        period=1_000_000_000L/Math.clamp(fps,30,1000);
    }

    int limit(long stamp,long index,int backlog) {
        if(stamp!=last) {
            long elapsed=stamp-last;
            if(last==0||index!=sequence+1||elapsed<=0||elapsed>=250_000_000L||backlog==0) {
                restricted=false;
                score=0;
            } else {
                if(elapsed>period+period/10)score=Math.min(3,score+1);
                else score=Math.max(0,score-1);
                if(score>=2)restricted=true;
                else if(score==0)restricted=false;
            }
            last=stamp;
            sequence=index;
        }
        return restricted?8:UploadBudget.FRAME_LIMIT;
    }
}
