package radio.audio;

/** Bounded spectrum tap for the same complex samples as the receiver's IF filter. */
public final class BasebandSpectrum {
    public static final int SIZE=1024;
    private final double[] i=new double[SIZE],q=new double[SIZE],re=new double[SIZE],im=new double[SIZE];
    private final double[] window=new double[SIZE];
    private int cursor,filled,points=SIZE,slow,fast;
    private long hz=Long.MIN_VALUE,last;
    public record Frame(long center,long stamp,int fftSize,float[] dbfs){
        public double rbw(){return 1.5*ComplexMixer.RATE/fftSize;}
    }
    public BasebandSpectrum(){for(int n=0;n<SIZE;n++)window[n]=.5-.5*Math.cos(Math.TAU*n/SIZE);}
    public Frame accept(double[] inI,double[] inQ,long center,long now){
        if(center!=hz||last!=0&&now-last>600_000_000L){hz=center;cursor=filled=0;last=0;}
        for(int n=0;n<inI.length;n++){
            i[cursor]=inI[n];q[cursor]=inQ[n];cursor=(cursor+1)&(SIZE-1);
        }
        filled=Math.min(SIZE,filled+inI.length);
        if(filled<points||last!=0&&now-last<120_000_000L)return null;
        long start=System.nanoTime();float[] db=spectrum(points);int used=points;last=now;
        if(System.nanoTime()-start>1_000_000){fast=0;if(++slow>=3){points=512;slow=0;}}
        else {slow=0;if(points==512&&++fast>=60){fast=0;points=SIZE;}}
        return new Frame(center,now,used,db);
    }
    float[] spectrum(int points){
        int stride=SIZE/points,bits=Integer.numberOfTrailingZeros(points);
        for(int n=0;n<points;n++){
            int j=Integer.reverse(n)>>>(32-bits),p=(cursor-points+n)&(SIZE-1);
            re[j]=i[p]*window[n*stride];im[j]=q[p]*window[n*stride];
        }
        for(int len=2;len<=points;len<<=1){
            double wr=Math.cos(-Math.TAU/len),wi=Math.sin(-Math.TAU/len);
            for(int j=0;j<points;j+=len){
                double r=1,s=0;
                for(int k=0;k<len/2;k++){
                    int a=j+k,b=a+len/2;double u=re[b]*r-im[b]*s,v=re[b]*s+im[b]*r;
                    re[b]=re[a]-u;im[b]=im[a]-v;re[a]+=u;im[a]+=v;
                    double next=r*wr-s*wi;s=s*wr+r*wi;r=next;
                }
            }
        }
        float[] out=new float[points];double norm=4./(points*(double)points);
        for(int k=0;k<points;k++){
            int j=(k+points/2)&(points-1);
            out[k]=(float)(10*Math.log10(Math.max(1e-14,(re[j]*re[j]+im[j]*im[j])*norm)));
        }
        return out;
    }
}
