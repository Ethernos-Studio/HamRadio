package radio;

/**
 * Adapter facade: HamRadio's link arithmetic now delegates to Groundwave's
 * pure-Java implementation. The original method names/signatures are retained
 * so existing Minecraft glue and tests keep working unchanged.
 */
final class LinkMath {
    static double freeSpace(double mhz,double metres){
        return dev.groundwave.propagation.LinkMath.freeSpace(mhz,metres);
    }
    static double horizonLoss(double metres,double a,double b){
        return dev.groundwave.propagation.LinkMath.horizonLoss(metres,a,b);
    }
    static double received(double watts,double txLine,double rxLine,double txGain,double rxGain,double path,double other){
        return dev.groundwave.propagation.LinkMath.received(watts,txLine,rxLine,txGain,rxGain,path,other);
    }
    static double dipole(double axisCos){
        return dev.groundwave.propagation.LinkMath.dipole(axisCos);
    }
    static double rubber(double verticalCos){
        return dev.groundwave.propagation.LinkMath.rubber(verticalCos);
    }
    public static double coax(double mhz,long meters){
        return dev.groundwave.rf.RadioPhysics.coax(mhz,meters);
    }
    static double directPath(double mhz,double metres,double horizontal,double txHeight,double rxHeight,double obstacles,double rain){
        return dev.groundwave.propagation.LinkMath.directPath(mhz,metres,horizontal,txHeight,rxHeight,obstacles,rain);
    }
    static double hopDistance(double height,double elevation){
        return dev.groundwave.propagation.LinkMath.hopDistance(height,elevation);
    }
    private LinkMath(){}
}
