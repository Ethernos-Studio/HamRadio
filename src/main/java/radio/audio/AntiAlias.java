package radio.audio;

/** FIR before the complex frequency shifter; 6 kHz pass band, 6.95 kHz stop band at 16 kHz. */
public final class AntiAlias {
    private static final double[] TAPS=kernel(127,6475.0/ComplexMixer.RATE);
    private final double[] samples=new double[TAPS.length];
    private int cursor;
    public double push(double x){
        samples[cursor]=x;
        double value=0;int n=cursor;
        for(int j=0;j<TAPS.length;j++){value+=TAPS[j]*samples[n];if(--n<0)n=samples.length-1;}
        if(++cursor==samples.length)cursor=0;
        return value;
    }
    private static double sinc(double x){return x==0?1:Math.sin(Math.PI*x)/(Math.PI*x);}
    private static double window(double x){return .42+.5*Math.cos(Math.PI*x)+.08*Math.cos(Math.TAU*x);}
    private static double[] kernel(int length,double cutoff){
        double[] taps=new double[length];double total=0;int center=length/2;
        for(int i=0;i<length;i++){double k=i-center;total+=taps[i]=2*cutoff*sinc(2*cutoff*k)*window(k/center);}
        for(int i=0;i<length;i++)taps[i]/=total;
        return taps;
    }
    /** Local file sample-rate conversion; bounded input, windowed sinc, with a rate-dependent cutoff. */
    public static double resampleAt(double[] in,int sourceRate,int targetRate,int index){
        double x=(double)index*sourceRate/targetRate;
        double cutoff=.43*Math.min(1,(double)targetRate/sourceRate);int radius=Math.max(32,(int)Math.ceil(30.0*sourceRate/targetRate));
        int first=(int)Math.ceil(x-radius),last=(int)Math.floor(x+radius);
        double sum=0,weight=0;
        for(int j=first;j<=last;j++){
            double d=x-j,w=2*cutoff*sinc(2*cutoff*d)*window(d/radius);
            sum+=w*in[Math.clamp(j,0,in.length-1)];weight+=w;
        }
        return sum/weight;
    }
}
