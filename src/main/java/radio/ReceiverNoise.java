package radio;

/** Adapter facade for Groundwave's P.372 receiver noise model, aligned with upstream 3.6.0 external-added noise semantics. */
final class ReceiverNoise {
    static final String DEFAULT=dev.groundwave.noise.ReceiverNoise.DEFAULT;
    record Parts(double thermal,double receiver,double external,int environment,boolean legacy){
        double antennaPortDbm(){return legacy?external:sum(thermal,external);}
        double total(){return legacy?sum(sum(thermal,receiver),external):sum(antennaPortDbm(),receiver);}
        /** Noise power at receiver input AFTER a passive pre-LNA attenuator: antenna noise scales by ATT loss, internal receiver noise does not. */
        double totalAtMixer(double attDb){return attDb<=0||legacy?total():sum(antennaPortDbm()-attDb,receiver);}
    }
    static double sum(double a,double b){return dev.groundwave.noise.ReceiverNoise.sum(a,b);}
    private static double lin(double dbm){return Math.pow(10.0,dbm/10.0);}
    private static double db(double power){return 10.0*Math.log10(Math.max(1e-30,power));}
    static Parts legacy(long hz,int bw,double weather,double thunder,int environment){
        var p=dev.groundwave.noise.ReceiverNoise.legacy(hz,bw,weather,thunder,environment);
        return new Parts(p.thermal(),p.receiver(),p.external(),p.environment(),true);
    }
    static Parts parts(long hz,int bw,int environment,double daylight,double weather,double thunder){
        return parts(hz,bw,environment,daylight,weather,thunder,0.8);
    }
    static Parts parts(long hz,int bw,int environment,double daylight,double weather,double thunder,double nfDb){
        var base=dev.groundwave.noise.ReceiverNoise.parts(hz,bw,environment,daylight,weather,thunder);
        double thermal=base.thermal();
        double nf=Double.isFinite(nfDb)?Math.max(0,nfDb):0.8;
        double receiver=thermal+10*Math.log10(Math.max(1e-4,Math.pow(10.0,nf/10.0)-1.0));
        // Groundwave base.external() is antenna-port external power kTB*Fa (dBm); convert to external-added noise (kTB*(Fa-1)).
        double extAdded=Math.max(thermal-200.0,db(Math.max(1e-30,lin(base.external())-lin(thermal))));
        return new Parts(thermal,receiver,extAdded,environment,false);
    }
    static double floor(long hz,int bw,int environment,double daylight,double weather,double thunder){
        return parts(hz,bw,environment,daylight,weather,thunder).total();
    }
    private ReceiverNoise(){}
}
