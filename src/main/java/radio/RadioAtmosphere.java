package radio;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import java.util.WeakHashMap;

final class RadioAtmosphere {
    private record Strike(Vec3 point,long tick){}
    private static final WeakHashMap<ServerLevel,Strike> LAST=new WeakHashMap<>();
    static void strike(ServerLevel level,Vec3 pos){LAST.put(level,new Strike(pos,level.getGameTime()));}
    static double strength(ServerLevel level,Vec3 pos){var s=LAST.get(level);if(s==null)return 0;
        double age=level.getGameTime()-s.tick;if(age<0||age>=12)return 0;
        return (.8-age/16)/(1+pos.distanceTo(s.point)/95);
    }
    private RadioAtmosphere(){}
}
