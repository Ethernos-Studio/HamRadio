package radio;

/** Adapter facade for Groundwave's P.372 receiver noise model, extended with upstream 3.4.0 per-model NF and passive ATT noise scaling. */
final class ReceiverNoise {
    static final String DEFAULT=dev.groundwave.noise.ReceiverNoise.DEFAULT;
    record Parts(double thermal,double receiver,double external,int environment,boolean legacy){
        double total(){return dev.groundwave.noise.ReceiverNoise.sum(
            dev.groundwave.noise.ReceiverNoise.sum(thermal,receiver),external);}
        /** Noise power after a passive pre-LNA attenuator: antenna-side noise drops by ATT, internal receiver noise does not. */
        double totalAtMixer(double attDb){return attDb<=0||legacy?total():sum(external-attDb,receiver);}
    }
    static double sum(double a,double b){return dev.groundwave.noise.ReceiverNoise.sum(a,b);}
    static Parts legacy(long hz,int bw,double weather,double thunder,int environment){
        var p=dev.groundwave.noise.ReceiverNoise.legacy(hz,bw,weather,thunder,environment);
        return new Parts(p.thermal(),p.receiver(),p.external(),p.environment(),p.legacy());
    }
    static Parts parts(long hz,int bw,int environment,double daylight,double weather,double thunder){
        return parts(hz,bw,environment,daylight,weather,thunder,0.8);
    }
    static Parts parts(long hz,int bw,int environment,double daylight,double weather,double thunder,double nfDb){
        var base=dev.groundwave.noise.ReceiverNoise.parts(hz,bw,environment,daylight,weather,thunder);
        double nf=Double.isFinite(nfDb)?Math.max(0,nfDb):0.8;
        double thermal=base.thermal();
        double receiver=thermal+10*Math.log10(Math.max(1e-4,Math.pow(10,nf/10)-1));
        return new Parts(thermal,receiver,base.external(),environment,false);
    }
    static double floor(long hz,int bw,int environment,double daylight,double weather,double thunder){
        return dev.groundwave.noise.ReceiverNoise.floor(hz,bw,environment,daylight,weather,thunder);
    }
    private ReceiverNoise(){}
}
