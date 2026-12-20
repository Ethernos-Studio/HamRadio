package radio;

/** P.372-14 Table 1 medians plus the inherited game atmosphere. All terms combined as power. */
final class ReceiverNoise {
    static final String DEFAULT="rural";
    record Parts(double thermal,double receiver,double external,int environment,boolean legacy){
        double total(){return sum(sum(thermal,receiver),external);}
    }
    static double sum(double a,double b){
        if(a==Double.NEGATIVE_INFINITY)return b;if(b==Double.NEGATIVE_INFINITY)return a;
        double hi=Math.max(a,b);return hi+10*Math.log10(1+Math.pow(10,(Math.min(a,b)-hi)/10));
    }
    static Parts legacy(long hz,int bw,double weather,double thunder,int environment){
        double thermal=-174+10*Math.log10(bw),receiver=thermal+10*Math.log10(Math.pow(10,.8)-1);
        double old=thermal+8+(hz<=30_000_000?19+weather:5)+thunder;
        return new Parts(thermal,receiver,old+10*Math.log10(-Math.expm1(Math.log(10)*(thermal+8-old)/10)),environment,true);
    }
    static Parts parts(long hz,int bw,int environment,double daylight,double weather,double thunder){
        double mhz=Math.max(.3,hz*1e-6);var p=PropagationProfile.current;var c=p.manMade()[Math.clamp(environment,0,3)];
        double beyond=mhz<=250?0:20*Math.log10(mhz/250);
        double man=c[0]-c[1]*Math.log10(Math.min(mhz,250))-beyond;
        double galaxy=p.galactic()[0]-p.galactic()[1]*Math.log10(mhz);
        double atmosphere=interpolate(mhz,p)+Math.clamp(daylight,0,1)*3-beyond+thunder;
        double thermal=-174+10*Math.log10(bw),receiver=thermal+10*Math.log10(Math.pow(10,.8)-1);
        return new Parts(thermal,receiver,thermal+sum(man,sum(galaxy,atmosphere))+weather,environment,false);
    }
    static double floor(long hz,int bw,int environment,double daylight,double weather,double thunder){return parts(hz,bw,environment,daylight,weather,thunder).total();}
    private static double interpolate(double mhz,PropagationProfile p){
        var frequency=p.atmosphereMhz();var factors=p.atmosphereFactor();
        for(int i=1;i<frequency.length;i++)if(mhz<=frequency[i]){
            double t=Math.clamp(Math.log(mhz/frequency[i-1])/Math.log(frequency[i]/frequency[i-1]),0,1);
            return factors[i-1]+t*(factors[i]-factors[i-1]);
        }
        return factors[factors.length-1];
    }
    private ReceiverNoise(){}
}
