package radio;

/** Adapter facade for Groundwave's ground/rain/two-ray detail model, with upstream 3.3.6 VHF ground image. */
final class RfDetail {
    private static final double C=299792458;
    enum Ground {
        SEA, FRESH, SOIL, DRY, BUILT;
        private dev.groundwave.propagation.RfDetail.Ground gw(){return dev.groundwave.propagation.RfDetail.Ground.valueOf(name());}
        double epsilon(){return gw().epsilon();}
        double conductivity(){return gw().conductivity();}
        double roughness(){return gw().roughness();}
    }
    static double bounce(Ground material,double mhz,double elevation){
        return dev.groundwave.propagation.RfDetail.bounce(
            dev.groundwave.propagation.RfDetail.Ground.valueOf(material.name()),mhz,elevation);
    }
    static double groundCorrection(Ground ground,double mhz,double metres){
        return dev.groundwave.propagation.RfDetail.groundCorrection(
            dev.groundwave.propagation.RfDetail.Ground.valueOf(ground.name()),mhz,metres);
    }
    static double groundImage(long hz,double height,double elevation,boolean vertical){
        if(hz>500_000_000||elevation<=0)return 0;
        // Reflection magnitude over land rises toward grazing; horizontal image is out-of-phase, vertical monopole in-phase.
        double rho=hz<=30_000_000?.46:Math.clamp(.82-.38*Math.sin(elevation),.45,.76);
        double phase=4*Math.PI*hz*height*Math.sin(elevation)/C;
        double power=1+rho*rho+(vertical?1:-1)*2*rho*Math.cos(phase);
        return Math.clamp(10*Math.log10(Math.max(.02,power)),hz<=30_000_000?-5:-14,20*Math.log10(1+rho));
    }
    static double twoRayDb(double relativeDb,long gameTime,double phaseOffset){
        return dev.groundwave.propagation.RfDetail.twoRayDb(relativeDb,gameTime,phaseOffset);
    }
    static double rainLoss(double mhz,double metres,boolean thunder){
        return dev.groundwave.propagation.RfDetail.rainLoss(mhz,metres,thunder);
    }
    static double rainLoss(double mhz,double metres,boolean thunder,double elevation,boolean vertical){
        return dev.groundwave.propagation.RfDetail.rainLoss(mhz,metres,thunder,elevation,vertical);
    }
    static double yagiElevation(long hz,double height){
        return dev.groundwave.propagation.RfDetail.yagiElevation(hz,height);
    }
    static double coupling(long hz,double separation){
        return dev.groundwave.propagation.RfDetail.coupling(hz,separation);
    }
    private RfDetail(){}
}
