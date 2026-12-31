package radio.audio;

public final class ChannelRules {
    public static boolean open(int sq,double snr,double dbm,double required){
        return sq==0||snr>=Math.max(required,(sq-1)*2.5)&&dbm>=-124+sq*3;
    }
    /** Squelch with a real receiver noise floor reference: narrow IF filters hear weak carriers below -120 dBm. */
    public static boolean open(int sq,double snr,double dbm,double required,double noiseFloorDbm){
        double floor=Double.isFinite(noiseFloorDbm)?Math.min(-124+sq*3,noiseFloorDbm+2.0+sq*2.5):-124+sq*3;
        return sq==0||snr>=Math.max(required,(sq-1)*2.5)&&dbm>=floor;
    }
    /** A valid route is required even with open squelch. SQL 0 only opens the noise floor. */
    public static boolean receives(boolean routeFound,boolean extended,int sq,double snr,double dbm,double required){
        return receives(routeFound,extended,sq,snr,dbm,required,Double.NaN);
    }
    public static boolean receives(boolean routeFound,boolean extended,int sq,double snr,double dbm,double required,double noiseFloorDbm){
        if(!routeFound||!Double.isFinite(snr)||!Double.isFinite(dbm))return false;
        double floor=Double.isFinite(noiseFloorDbm)?Math.min(-124+sq*3,noiseFloorDbm+2.0+sq*2.5):-124+sq*3;
        return snr>=required&&(extended?dbm>=-160&&open(sq,snr,dbm,required,noiseFloorDbm):dbm>=floor);
    }
    /**
     * CW admission gate: a CW signal detuned by deltaHz produces audio pitch (700 + deltaHz).
     * It is audible if that pitch lands inside the operator's filter passband centred on pitchHz.
     */
    public static boolean cwPass(double deltaHz,int pitchHz,int bandwidthHz){
        if(!Double.isFinite(deltaHz)||Math.abs(deltaHz)>ComplexMixer.MAX_OFFSET-20)return false;
        double tone=700.0+deltaHz;
        return tone>=80&&tone<=ComplexMixer.RATE/2-200&&Math.abs(tone-pitchHz)<=bandwidthHz*0.5+70;
    }
    public static boolean carrier(boolean routeFound,double snr,double dbm,double required){
        return routeFound&&Double.isFinite(snr)&&snr>=required&&dbm>=-160;
    }
    public static float gain(double signal){return (float)(.006*Math.pow(10,(Math.clamp(signal,-180,60)+110)/20));}
    public static boolean pass(long delta,int bandwidth){return Math.abs(delta)<=Math.min(ComplexMixer.MAX_OFFSET,Math.max(220,bandwidth/2));}
    public static double offset(long carrier,long receiver,int txOscillator,int rxOscillator,double doppler){
        double lo=(Math.floorMod((long)rxOscillator-txOscillator,401)-200)*.008;
        return (double)carrier-receiver+lo+doppler;
    }
    private ChannelRules(){}
}
