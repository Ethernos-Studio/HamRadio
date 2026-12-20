package radio.aprs;

import java.util.Arrays;

/** Continuous-phase, NRZI modem with symbol-synchronous quadrature correlation at 16 kHz. */
public final class Afsk {
    public static final int RATE=16000, FRAME=320;
    public enum Profile {
        VHF(1200,1200,2200), HF(300,1600,1800);
        public final int baud,mark,space;
        Profile(int baud,int mark,int space){this.baud=baud;this.mark=mark;this.space=space;}
    }
    public static Profile profile(long hz){return hz==10_147_600?Profile.HF:hz>=144_000_000&&hz<=148_000_000?Profile.VHF:null;}
    private static int edge(int bit,Profile p){return (bit*RATE+p.baud-1)/p.baud;}
    public static short[] modulate(boolean[] hdlc,Profile p){
        short[] pcm=new short[edge(hdlc.length,p)];double phase=0;boolean tone=true;
        for(int b=0;b<hdlc.length;b++){
            if(!hdlc[b])tone=!tone;
            double step=2*Math.PI*(tone?p.mark:p.space)/RATE;
            for(int n=edge(b,p),end=edge(b+1,p);n<end;n++){
                pcm[n]=(short)Math.round(22000*Math.sin(phase));phase+=step;if(phase>=2*Math.PI)phase-=2*Math.PI;
            }
        }
        return pcm;
    }
    public static final class Decoder {
        private final Profile profile;
        private final boolean[] bits;
        private final double[][] bases;
        private int samples,symbol,offset;
        private double c1,s1,c2,s2;
        private boolean last=true;
        public Decoder(Profile p,int count){
            profile=p;bits=new boolean[count];bases=Basis.TABLE[p.ordinal()];
        }
        public void push(double sample){
            if(symbol>=bits.length)return;
            c1+=bases[0][offset]*sample;s1+=bases[1][offset]*sample;
            c2+=bases[2][offset]*sample;s2+=bases[3][offset]*sample;offset++;
            if(++samples==edge(symbol+1,profile)){
                boolean tone=c1*c1+s1*s1>c2*c2+s2*s2;bits[symbol++]=tone==last;last=tone;
                c1=s1=c2=s2=0;offset=0;
            }
        }
        public boolean[] bits(){return Arrays.copyOf(bits,symbol);}
        public Ax25.Frame finish(){return symbol==bits.length?Ax25.decode(bits):null;}
    }
    private static final class Basis {
        static final double[][][] TABLE=Arrays.stream(Profile.values()).map(Basis::make).toArray(double[][][]::new);
        static double[][] make(Profile p){
            double[][] v=new double[4][edge(1,p)];
            for(int n=0;n<v[0].length;n++){
                double a=2*Math.PI*n*p.mark/RATE,b=2*Math.PI*n*p.space/RATE;
                v[0][n]=Math.cos(a);v[1][n]=Math.sin(a);v[2][n]=Math.cos(b);v[3][n]=Math.sin(b);
            }return v;
        }
    }
    public static Ax25.Frame demodulate(short[] pcm,Profile p,int symbols){
        var rx=new Decoder(p,symbols);for(short x:pcm)rx.push(x);return rx.finish();
    }
    private Afsk(){}
}
