package radio;

/** Adapter facade for Groundwave's HamRadio 3.2 P.372 receiver noise model. */
final class ReceiverNoise {
    static final String DEFAULT=dev.groundwave.noise.ReceiverNoise.DEFAULT;
    record Parts(double thermal,double receiver,double external,int environment,boolean legacy){
        double total(){return dev.groundwave.noise.ReceiverNoise.sum(
            dev.groundwave.noise.ReceiverNoise.sum(thermal,receiver),external);}
    }
    static double sum(double a,double b){return dev.groundwave.noise.ReceiverNoise.sum(a,b);}
    static Parts legacy(long hz,int bw,double weather,double thunder,int environment){
        var p=dev.groundwave.noise.ReceiverNoise.legacy(hz,bw,weather,thunder,environment);
        return new Parts(p.thermal(),p.receiver(),p.external(),p.environment(),p.legacy());
    }
    static Parts parts(long hz,int bw,int environment,double daylight,double weather,double thunder){
        var p=dev.groundwave.noise.ReceiverNoise.parts(hz,bw,environment,daylight,weather,thunder);
        return new Parts(p.thermal(),p.receiver(),p.external(),p.environment(),p.legacy());
    }
    static double floor(long hz,int bw,int environment,double daylight,double weather,double thunder){
        return dev.groundwave.noise.ReceiverNoise.floor(hz,bw,environment,daylight,weather,thunder);
    }
    private ReceiverNoise(){}
}
