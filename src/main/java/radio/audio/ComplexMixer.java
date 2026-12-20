package radio.audio;

/** Adapter facade for Groundwave's 3.2 streaming SSB mixer with multipath taps. */
public final class ComplexMixer {
    public static final int RATE=dev.groundwave.audio.ComplexMixer.RATE;
    public static final double MAX_OFFSET=dev.groundwave.audio.ComplexMixer.MAX_OFFSET;
    private final dev.groundwave.audio.ComplexMixer delegate=new dev.groundwave.audio.ComplexMixer();
    public void multipath(long carrier){delegate.multipath(carrier);}
    public static boolean allowed(double hz){return dev.groundwave.audio.ComplexMixer.allowed(hz);}
    public void add(double sample,double gain,double hz,double[] i,double[] q,int at){delegate.add(sample,gain,hz,i,q,at);}
}
