package radio.audio;

/** Keyed oscillator with phase continuity and roughly 2ms click suppression. */
public final class CwTone {
    public static final long SAMPLE_NANOS=62_500L;
    private static final double CHIRP_DECAY=Math.pow(5./14,1./20);
    private double phase,envelope,chirp,frequency=700;
    private boolean held;
    public double sample(boolean down,double level){
        if(down&&!held)chirp=14;held=down;
        envelope+=((down?level:0)-envelope)*.034;
        var value=envelope*Math.sin(phase);frequency=700+chirp;phase+=Math.TAU*frequency/ComplexMixer.RATE;chirp*=CHIRP_DECAY;if(phase>=Math.TAU)phase-=Math.TAU;
        return value;
    }
    public double frequency(){return frequency;}
    public boolean ringing(){return envelope>.00025;}
}
