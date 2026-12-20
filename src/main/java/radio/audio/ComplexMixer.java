package radio.audio;

/** One streaming state per transmitter at this receiver. Voicing/AFSK stays in the positive audio band. */
public final class ComplexMixer {
    public static final int RATE=16_000;
    public static final double MAX_OFFSET=1050;
    private final Hilbert hilbert=new Hilbert();
    private final AntiAlias antialias=new AntiAlias();
    private double phase,dc,offset,amplitude;
    private boolean initialized;
    private DelaySpread echoes;
    public void multipath(long carrier){
        if(carrier==0){echoes=null;return;}
        if(echoes==null)echoes=new DelaySpread();
        echoes.tune(carrier);
    }
    public static boolean allowed(double hz){return Double.isFinite(hz)&&Math.abs(hz)<=MAX_OFFSET;}
    public void add(double sample,double gain,double hz,double[] i,double[] q,int at){
        if(!Double.isFinite(sample)||!Double.isFinite(gain)||!allowed(hz))return;
        if(!initialized){offset=hz;initialized=true;}
        offset+=.003*(Math.clamp(hz,-MAX_OFFSET,MAX_OFFSET)-offset);
        var low=antialias.push(sample);dc+=.041*(low-dc);
        hilbert.push(low-dc);
        amplitude+=(gain-amplitude)*(gain>amplitude?.075:.055);
        double re=hilbert.real(),im=hilbert.imag(),cos=Math.cos(phase),sin=Math.sin(phase);
        double x=re*cos-im*sin,y=re*sin+im*cos;
        if(echoes==null){i[at]+=amplitude*x;q[at]+=amplitude*y;}
        else echoes.add(x,y,amplitude,i,q,at);
        phase+=Math.TAU*offset/RATE;
        if(phase>Math.TAU)phase-=Math.TAU;if(phase<0)phase+=Math.TAU;
    }
}
