package radio.audio;

/** Two fixed complex echo taps. Slow path-budget QSB remains separate. */
public final class DelaySpread {
    public static final double EARLY=200e-6,LATE=650e-6;
    private static final double A=Math.pow(10,-6./20),B=Math.pow(10,-12./20);
    private final double[] real=new double[16],imag=new double[16];
    private final double[] c=new double[2],s=new double[2];
    private static final double[] DELAYS={EARLY,LATE};
    private static final double[] AMPLITUDES={A,B};
    private static final int[] OFFSETS=new int[2];
    private static final double[][] WEIGHTS=new double[2][4];
    static {
        for(int tap=0;tap<2;tap++){
            double samples=DELAYS[tap]*ComplexMixer.RATE;
            int floor=(int)samples;OFFSETS[tap]=floor-1;double frac=samples-floor;
            for(int k=0;k<4;k++){
                double w=1;for(int j=0;j<4;j++)if(j!=k)w*=(frac+1-j)/(k-j);
                WEIGHTS[tap][k]=w;
            }
        }
    }
    private int index;
    private long carrier=Long.MIN_VALUE;
    void tune(long hz){
        if(hz==carrier)return;carrier=hz;
        for(int t=0;t<2;t++){
            double phase=-Math.TAU*Math.IEEEremainder(hz*DELAYS[t],1);
            c[t]=Math.cos(phase)*AMPLITUDES[t];s[t]=Math.sin(phase)*AMPLITUDES[t];
        }
    }
    void add(double i,double q,double gain,double[] outI,double[] outQ,int at){
        real[index]=i;imag[index]=q;
        double r=i,z=q;
        for(int t=0;t<2;t++){
            double a=0,b=0;
            for(int k=0;k<4;k++){
                int p=(index-OFFSETS[t]-k)&15;double w=WEIGHTS[t][k];
                a+=real[p]*w;b+=imag[p]*w;
            }
            r+=a*c[t]-b*s[t];z+=a*s[t]+b*c[t];
        }
        outI[at]+=gain*r;outQ[at]+=gain*z;index=(index+1)&15;
    }
    /** Ideal-tap reference (ignores small fractional-delay interpolation error near Nyquist). */
    public static double responseDb(long hz,double audioHz){
        double p=-Math.TAU*Math.IEEEremainder((hz+audioHz)*EARLY,1),q=-Math.TAU*Math.IEEEremainder((hz+audioHz)*LATE,1);
        return 20*Math.log10(Math.hypot(1+A*Math.cos(p)+B*Math.cos(q),A*Math.sin(p)+B*Math.sin(q)));
    }
}
