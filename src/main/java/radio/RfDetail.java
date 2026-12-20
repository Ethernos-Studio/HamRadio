package radio;

/** Adapter facade for Groundwave's 3.2 ground/rain/image/two-ray detail model. */
final class RfDetail {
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
        return dev.groundwave.propagation.RfDetail.groundImage(hz,height,elevation,vertical);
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
