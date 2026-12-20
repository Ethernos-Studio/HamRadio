package radio;

import net.minecraft.world.phys.Vec3;

/** Shared range limit for filtering and clipping propagation paths. */
public final class WaveRange {
    public static final int BLOCKS=2048;
    private static final double LIMIT_SQUARED=(double)BLOCKS*BLOCKS;
    public record Span(double start,double end) {}

    public static Span clip(Vec3 a,Vec3 b,Vec3 eye) {
        Vec3 segment=b.subtract(a), offset=eye.subtract(a);
        double length=segment.length();
        if(length<1e-8)return null;
        Vec3 axis=segment.scale(1/length);
        double along=offset.dot(axis);
        double radiusSquared=LIMIT_SQUARED-offset.subtract(axis.scale(along)).lengthSqr();
        if(radiusSquared<=0)return null;
        double radius=Math.sqrt(radiusSquared);
        double start=Math.max(0,along-radius),end=Math.min(length,along+radius);
        return end>start?new Span(start,end):null;
    }

    private WaveRange() {}
}
