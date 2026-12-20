package radio.audio;

public final class Agc {
    private final double attack,release,maxGain;
    private double envelope=.05;
    public Agc(double attackMs,double releaseMs,double maxGain){
        attack=coefficient(attackMs);release=coefficient(releaseMs);this.maxGain=maxGain;
    }
    private static double coefficient(double ms){return -Math.expm1(-1000/(ComplexMixer.RATE*ms));}
    public double apply(double sample){
        double amplitude=Math.abs(sample);
        envelope+=(amplitude-envelope)*(amplitude>envelope?attack:release);
        return Math.clamp(sample*Math.min(maxGain,.22/Math.max(envelope,.005)),-.91,.91);
    }
}
