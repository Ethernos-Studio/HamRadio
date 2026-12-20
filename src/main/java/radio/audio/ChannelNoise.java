package radio.audio;

import java.util.Random;

public final class ChannelNoise {
    private final Random rng;
    private double crackle;
    public ChannelNoise(long seed){rng=new Random(seed);}
    public void add(double[] i,double[] q,int n,double sigma,double storm){
        double gain=envelope(sigma,storm);
        i[n]+=gain*rng.nextGaussian();q[n]+=gain*rng.nextGaussian();
    }
    public double microphone(double input,double sigma,double storm){return Math.clamp(input+Math.clamp(envelope(sigma,storm)*rng.nextGaussian(),-.08,.08),-.999,.999);}
    private double envelope(double sigma,double storm){
        if(storm>0&&rng.nextDouble()<storm*.004)crackle=Math.max(crackle,storm*(.05+.16*rng.nextDouble()));
        double gain=sigma+crackle;
        crackle*=.992;return gain;
    }
}
