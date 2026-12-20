package radio;

/** Adapter facade for Groundwave's S-meter/needle/foldback display model. */
public final class Instrument {
    public static double reference(long hz){return dev.groundwave.rf.Instrument.reference(hz);}
    public static double sPosition(double dbm,long hz){return dev.groundwave.rf.Instrument.sPosition(dbm,hz);}
    public static String sText(double dbm,long hz){return dev.groundwave.rf.Instrument.sText(dbm,hz);}
    public static double swrPosition(double ratio){return dev.groundwave.rf.Instrument.swrPosition(ratio);}
    public static String swrText(double ratio){return dev.groundwave.rf.Instrument.swrText(ratio);}
    public static double approach(double previous,double target,double seconds){return dev.groundwave.rf.Instrument.approach(previous,target,seconds);}
    public static double foldback(double swr){return dev.groundwave.rf.Instrument.foldback(swr);}
    private Instrument(){}
}
