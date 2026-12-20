package radio;

/** Adapter facade for Groundwave's ITU-R P.838-3 rain attenuation. */
final class RainAttenuation {
    static double specific(double ghz,double mmHour,double elevation,double tilt){
        return dev.groundwave.propagation.RainAttenuation.specific(ghz,mmHour,elevation,tilt);
    }
    private RainAttenuation(){}
}
