package radio.audio;

/** Adapter facade for Groundwave's 3.2 chirp/decay CW tone. */
public final class CwTone {
    public static final long SAMPLE_NANOS=dev.groundwave.audio.CwTone.SAMPLE_NANOS;
    private final dev.groundwave.audio.CwTone delegate=new dev.groundwave.audio.CwTone();
    public double sample(boolean down,double level){return delegate.sample(down,level);}
    public double frequency(){return delegate.frequency();}
    public boolean ringing(){return delegate.ringing();}
}
