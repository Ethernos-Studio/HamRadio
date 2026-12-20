package radio.audio;

/** Cascaded Butterworth high/low sections on both complex branches. */
public final class IfFilter {
    private final Biquad hiI=new Biquad(),loI=new Biquad(),hiQ=new Biquad(),loQ=new Biquad();
    private double low=-1,high=-1;
    public void band(double low,double high){
        if(this.low==low&&this.high==high)return;this.low=low;this.high=high;
        hiI.configure(low,true);hiQ.configure(low,true);loI.configure(high,false);loQ.configure(high,false);
    }
    public double real(double i,double q){loQ.next(hiQ.next(q));return loI.next(hiI.next(i));}
    private static final class Biquad {
        double a1,a2,b0,b1,b2,z1,z2;
        void configure(double hz,boolean high){
            double w=Math.TAU*hz/ComplexMixer.RATE,c=Math.cos(w),a=Math.sin(w)/Math.sqrt(2), norm=1/(1+a);
            b0=(high?1+c:1-c)*.5*norm;b1=(high?-2:2)*b0;b2=b0;a1=-2*c*norm;a2=(1-a)*norm;
        }
        double next(double x){double y=b0*x+z1;z1=b1*x-a1*y+z2;z2=b2*x-a2*y;return y;}
    }
}
