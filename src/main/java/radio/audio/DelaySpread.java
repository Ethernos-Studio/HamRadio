package radio.audio;

/** Adapter facade for Groundwave's fixed 200/650 microsecond complex echo taps. */
public final class DelaySpread {
    public static final double EARLY=dev.groundwave.audio.DelaySpread.EARLY;
    public static final double LATE=dev.groundwave.audio.DelaySpread.LATE;
    private final dev.groundwave.audio.DelaySpread delegate=new dev.groundwave.audio.DelaySpread();
    void tune(long hz){delegate.tune(hz);}
    void add(double i,double q,double gain,double[] outI,double[] outQ,int at){delegate.add(i,q,gain,outI,outQ,at);}
    public static double responseDb(long hz,double audioHz){return dev.groundwave.audio.DelaySpread.responseDb(hz,audioHz);}
}
