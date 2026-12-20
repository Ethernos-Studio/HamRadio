package radio.aprs;

import java.util.UUID;

/** Deterministic packet-radio channel arbitration independent of world and player APIs. */
public final class PacketAccess {
    public static long mix(long x){x=(x^(x>>>30))*0xbf58476d1ce4e5b9L;x=(x^(x>>>27))*0x94d049bb133111ebL;return x^(x>>>31);}
    private static long hash(long seq,UUID station){return mix(seq^station.getMostSignificantBits()^Long.rotateLeft(station.getLeastSignificantBits(),23));}
    public static int backoff(long tick,UUID station){return 1+(int)(hash(tick,station)&7);}
    public static double survival(double snr,int length){return Math.max(0,1-Math.exp(-(snr-8)/4))*Math.max(.7,1-.06*Math.max(0,length-40));}
    public static boolean survives(double snr,int length,long seq,UUID receiver){return (hash(seq,receiver)>>>11)*0x1.0p-53<survival(snr,length);}
    public static boolean captured(double strongest,double second){return Double.isFinite(strongest)&&strongest-second>6;}
    private PacketAccess(){}
}
