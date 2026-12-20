package radio.audio;

/** Causal Blackman-windowed Hilbert FIR; the real branch has the identical delay. */
public final class Hilbert {
    public static final int DELAY=63;
    private static final int SIZE=2*DELAY+1;
    private static final double[] H=new double[SIZE];
    static {for(int i=0;i<SIZE;i++){int k=i-DELAY;if((k&1)!=0)H[i]=2/(Math.PI*k)*(.42-.5*Math.cos(Math.TAU*i/(SIZE-1))+.08*Math.cos(2*Math.TAU*i/(SIZE-1)));}}
    private final double[] ring=new double[SIZE];
    private int at;
    public void push(double value){at=(at+1)%SIZE;ring[at]=value;}
    public double real(){return ring[(at+SIZE-DELAY)%SIZE];}
    public double imag(){double sum=0;int j=at;for(int k=0;k<SIZE;k+=2){sum+=H[k]*ring[j];j-=2;if(j<0)j+=SIZE;}return sum;}
}
