package radio.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import radio.Device;
import radio.FixedAiming;
import radio.FrontPanels;
import radio.HamRadio;
import radio.AntennaGeometry;
import radio.RotatorGeometry;
import radio.YagiDesign;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import java.util.*;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class DockRenderer implements BlockEntityRenderer<Device,DockRenderer.State> {
    /** Client-side glide state for fixed antennas: serial -> {az,el displayed, lastSeenNanos}. Keyed by the
     *  device serial (dimension-independent) and pruned when an antenna stops rendering, so removed or
     *  distant antennas no longer accumulate stale entries until the old clear-all cap. */
    private static final java.util.HashMap<java.util.UUID,double[]> FIXED_SMOOTH=new java.util.HashMap<>();
    final ItemModelResolver items;
    DockRenderer(BlockEntityRendererProvider.Context c){items=c.itemModelResolver();}
    static final class State extends BlockEntityRenderState{final ItemStackRenderState radio=new ItemStackRenderState();float yRot,spin,rotAz,rotEl,fixedEl;boolean burnt;String kind;long hz;double installedHeight;final Map<String,ItemStackRenderState> pieces=new HashMap<>();}
    @Override public State createRenderState(){return new State();}
    @Override public void extractRenderState(Device d,State s,float t,Vec3 camera,ModelFeatureRenderer.CrumblingOverlay breaking){
        BlockEntityRenderer.super.extractRenderState(d,s,t,camera,breaking);s.radio.clear();s.pieces.clear();s.kind=d.kind;s.hz=d.antennaHz;s.burnt=d.burnt;s.fixedEl=0;s.installedHeight=0;
        if(d.isRoot()&&d.kind.equals("battery"))s.pieces.put("machine",part(d,"battery_"+(d.switchedOn()?1:0)+d.bars));
        if(d.isRoot()&&d.kind.equals("solar_panel"))s.pieces.put("machine",part(d,"solar_panel"+(d.dustVisual>0?d.dustVisual:"_clean")));
        s.yRot=switch(d.facing()){case EAST->-90;case SOUTH->180;case WEST->90;default->0;};
        if(d.isRoot()&&!d.burnt&&d.display().primary()>0){
            var layout=FrontPanels.of(d.kind);
            if(layout!=null&&!layout.hand()){
                var stack=new ItemStack(HamRadio.ITEMS.get(d.kind));
                stack.set(DataComponents.ITEM_MODEL,HamRadio.id(d.kind+"_readout"));
                d.display().apply(stack,"");
                var display=new ItemStackRenderState();
                items.updateForTopItem(display,stack,ItemDisplayContext.NONE,d.getLevel(),null,0);
                s.pieces.put("display",display);
            }
        }
        if(d.isRoot()&&d.kind.equals("wind_turbine")){
            s.spin=d.rotorPhase(d.getLevel().getGameTime(),t);
            s.pieces.put("rotor",part(d,"wind_rotor"));
        }
        if(d.isRoot()&&RotatorGeometry.isRotatorFamily(d.kind)){
            s.rotAz=(float)d.rotatorAim().az();s.rotEl=(float)d.rotatorAim().el();s.yRot=0;
            String suffix=s.burnt?"_burnt":"";
            s.pieces.put("rot_mast",part(d,"rotator_yagi_mast"+suffix));
            s.pieces.put("rot_yoke",part(d,"rotator_yagi_yoke"+suffix));
            s.pieces.put("rot_head",part(d,"rotator_yagi_head"+suffix));
            String rodBase=YagiDesign.isRotator(d.kind)?"yagi":d.kind;
            for(var r:RotatorGeometry.elements(s.kind,s.hz))s.pieces.computeIfAbsent(r.material(),m->part(d,rodBase+"_"+m+"_rod"));
            return;
        }
        if(d.isRoot()&&AntennaGeometry.TYPES.contains(d.kind)){
            String modelKind=YagiDesign.isKind(d.kind)?"yagi":d.kind;
            if(!d.antennaClear||s.hz<=0){s.pieces.put("base",part(d,modelKind+"_marker"));return;}
            String suffix=s.burnt?"_burnt":"";
            // Fixed antennas used to snap to the new aim in a single frame, so aiming them at the moon
            // (or nudging) showed no visible rotation at all. Glide towards the target like a real motor.
            var key=d.serial();
            if(FIXED_SMOOTH.size()>512)pruneSmooth();
            double[] sm=FIXED_SMOOTH.computeIfAbsent(key,k->new double[]{d.fixedAim().az(),d.fixedAim().el(),0});
            sm[2]=System.nanoTime();
            double ta=d.fixedAim().az(),te=d.fixedAim().el();
            double da=Math.IEEEremainder(ta-sm[0],360),de=te-sm[1],step=1.0;
            if(Math.abs(da)<=step&&Math.abs(de)<=step){sm[0]=ta;sm[1]=te;}
            // No clamp here: FixedAiming validates el in [-90,90] server-side and the glide interpolates
            // between two valid values — clamping to the rotator's mechanical range (-10..95) froze
            // legitimately steep fixed antennas (dish pointing down from a wall) at -10.
            else{sm[0]=RotatorGeometry.wrap(sm[0]+Math.copySign(Math.min(Math.abs(da),step),da));sm[1]=sm[1]+Math.copySign(Math.min(Math.abs(de),step),de);}
            s.yRot=-(float)sm[0];s.fixedEl=(float)sm[1];
            // Mast lift follows the smoothed aim too, so pole length and antenna tilt move together.
            s.installedHeight=FixedAiming.height(d.kind,s.hz,new RotatorGeometry.Aim(sm[0],sm[1]));
            s.pieces.put("mast",part(d,modelKind+"_installed_support"+suffix));
            s.pieces.put("head",part(d,modelKind+"_installed_head"+suffix));
            if(d.kind.equals("microwave_dish"))s.pieces.put("dish",part(d,"microwave_dish_reflector"+(s.burnt?"_burnt":"")));
            else for(var r:AntennaGeometry.displayElements(d.kind,s.hz,s.burnt))s.pieces.computeIfAbsent(r.material(),m->part(d,modelKind+"_"+m+"_rod"));
        }
        if(d.kind.equals("handheld_dock")&&!d.docked.isEmpty()){
            var stack=d.docked;
            var custom=stack.get(DataComponents.CUSTOM_MODEL_DATA);
            if(custom!=null&&!custom.strings().isEmpty()&&Set.of("rubber_duck","portable_yagi").contains(custom.strings().getFirst())){
                var id=net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
                if(id.getNamespace().equals("hamradio")){
                    stack=stack.copy();stack.set(DataComponents.ITEM_MODEL,HamRadio.id(id.getPath()+"_"+custom.strings().getFirst()+"_dock"));
                }
            }
            items.updateForTopItem(s.radio,stack,ItemDisplayContext.NONE,d.getLevel(),null,0);
            s.yRot=switch(d.facing()){case EAST->-90;case SOUTH->180;case WEST->90;default->0;};
        }
    }
    ItemStackRenderState part(Device d,String id){
        var render=new ItemStackRenderState();var item=new ItemStack(HamRadio.ITEMS.get(d.kind));item.set(DataComponents.ITEM_MODEL,HamRadio.id(id));
        items.updateForTopItem(render,item,ItemDisplayContext.NONE,d.getLevel(),null,0);return render;
    }
    @Override public boolean shouldRenderOffScreen(){return true;}
    @Override public int getViewDistance(){return 128;}
    @Override public void submit(State s,PoseStack p,SubmitNodeCollector nodes,CameraRenderState cam){
        if(!s.pieces.isEmpty()){
            p.pushPose();p.translate(.5,0,.5);p.mulPose(Axis.YP.rotationDegrees(s.yRot));
            if(s.pieces.containsKey("display")){p.translate(0,.5,0);draw(s.pieces.get("display"),p,nodes,s);}
            else if(s.pieces.containsKey("machine")){p.translate(0,.5,0);draw(s.pieces.get("machine"),p,nodes,s);}
            else if(s.pieces.containsKey("rot_mast")){
                double y=RotatorGeometry.pivot(s.kind,s.hz,new RotatorGeometry.Aim(s.rotAz,s.rotEl));float ms=(float)((y-.425-RotatorGeometry.CRADLE_DROP)/2.975);
                p.pushPose();p.translate(0,ms*.5/.32,0);p.scale(1f/.32f,ms/.32f,1f/.32f);draw(s.pieces.get("rot_mast"),p,nodes,s);p.popPose();
                p.translate(0,y,0);p.mulPose(Axis.YP.rotationDegrees(-s.rotAz));
                p.pushPose();p.translate(0,.5,0);draw(s.pieces.get("rot_yoke"),p,nodes,s);p.popPose();
                p.mulPose(Axis.XP.rotationDegrees(s.rotEl));
                p.pushPose();p.translate(0,.5,0);draw(s.pieces.get("rot_head"),p,nodes,s);p.popPose();
                if(s.hz>0)for(var r:RotatorGeometry.elements(s.kind,s.hz))submitRod(r,s,p,nodes);
            }
            else if(s.pieces.containsKey("rotor")){
                p.translate(0,3.5,3.45/16-.5);p.mulPose(Axis.ZP.rotationDegrees(s.spin));draw(s.pieces.get("rotor"),p,nodes,s);
            }else if(s.pieces.containsKey("base")){
                p.translate(0,.5,0);draw(s.pieces.get("base"),p,nodes,s);
            }else{
                if(s.kind.equals("portable_hf")){
                    drawPortable(s,p,nodes);p.popPose();return;
                }
                double pivot=AntennaGeometry.height(s.kind,s.hz);
                float mast=(float)(s.installedHeight/3);
                p.pushPose();p.translate(0,mast*.5/.33,0);p.scale(1f/.33f,mast/.33f,1f/.33f);draw(s.pieces.get("mast"),p,nodes,s);p.popPose();
                p.translate(0,s.installedHeight,0);
                p.mulPose(Axis.XP.rotationDegrees(s.fixedEl));
                p.pushPose();p.translate(0,.5/.33-3,0);p.scale(1f/.33f,1f/.33f,1f/.33f);draw(s.pieces.get("head"),p,nodes,s);p.popPose();
                if(s.pieces.containsKey("dish")){
                    float scale=(float)(AntennaGeometry.dishDiameter(s.hz)/1.5/.65);p.scale(scale,scale,scale);draw(s.pieces.get("dish"),p,nodes,s);
                }else{
                    p.translate(0,-pivot,0);
                    for(var r:AntennaGeometry.displayElements(s.kind,s.hz,s.burnt))submitRod(r,s,p,nodes);
                }
            }p.popPose();
        }
        if(s.radio.isEmpty())return;p.pushPose();p.translate(.5,.434,.5);p.mulPose(Axis.YP.rotationDegrees(s.yRot));p.scale(.72f,.72f,.72f);
        s.radio.submit(p,nodes,s.lightCoords,OverlayTexture.NO_OVERLAY,0);p.popPose();
    }
    private static void drawPortable(State state,PoseStack pose,SubmitNodeCollector nodes){
        final double join=4.38/(16*.6);
        pose.pushPose();pose.translate(0,.5/.6,0);pose.scale(1f/.6f,1f/.6f,1f/.6f);
        draw(state.pieces.get("mast"),pose,nodes,state);pose.popPose();
        float scale=(float)((state.installedHeight-join)/(AntennaGeometry.PORTABLE_HF_HEIGHT-join));
        pose.pushPose();pose.translate(0,join+scale*(.5/.6-join),0);pose.scale(1f/.6f,scale/.6f,1f/.6f);
        draw(state.pieces.get("head"),pose,nodes,state);pose.popPose();
    }
    /** Removes glide entries not rendered for over 10 seconds (removed / out-of-view antennas). */
    private static void pruneSmooth(){
        long cutoff=System.nanoTime()-10_000_000_000L;
        FIXED_SMOOTH.values().removeIf(v->v[2]<cutoff);
    }
    static void submitRod(AntennaGeometry.Rod r,State s,PoseStack p,SubmitNodeCollector nodes){
                    float dx=(float)(r.b().x()-r.a().x()),dy=(float)(r.b().y()-r.a().y()),dz=(float)(r.b().z()-r.a().z());
                    float len=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);if(len<1e-6)return;
                    p.pushPose();p.translate((r.a().x()+r.b().x())/2,(r.a().y()+r.b().y())/2,(r.a().z()+r.b().z())/2);
                    p.mulPose(new Quaternionf().rotationTo(new Vector3f(0,1,0),new Vector3f(dx/len,dy/len,dz/len)));p.scale((float)r.width(),len,(float)r.width());draw(s.pieces.get(r.material()),p,nodes,s);p.popPose();
    }
    static void draw(ItemStackRenderState item,PoseStack p,SubmitNodeCollector nodes,State s){item.submit(p,nodes,s.lightCoords,OverlayTexture.NO_OVERLAY,0);}
}
