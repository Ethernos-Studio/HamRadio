package radio.client;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;
import radio.Packets;

final class AntennaPreview {
    static Packets.Placement preview;
    private static boolean wasAttack;
    static void init(){
        AttackBlockCallback.EVENT.register((player,level,hand,pos,side)->{
            if(level.isClientSide()&&preview!=null&&preview.active()){cancel();return InteractionResult.FAIL;}
            return InteractionResult.PASS;
        });
        net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.register((player,level,hand,entity,hit)->{
            if(level.isClientSide()&&preview!=null&&preview.active()){cancel();return InteractionResult.FAIL;}
            return InteractionResult.PASS;
        });
        LevelRenderEvents.COLLECT_SUBMITS.register(ctx->{
            var current=preview;if(current==null||!current.active())return;
            var camera=ctx.levelState().cameraRenderState.pos;
            var pose=ctx.poseStack();pose.pushPose();
            ctx.submitNodeCollector().submitCustomGeometry(pose,RenderTypes.debugQuads(),(matrix,v)->{
                for(long[] group:new long[][]{current.blue(),current.red()}){
                    int color=group==current.blue()?0x503780ff:0x80fa352b;
                    for(long p:group){BlockPos q=BlockPos.of(p);
                        // The red box slightly surrounds the full occupied cube so its front face stays visible.
                        float margin=group==current.blue()?.015f:-.009f;
                        double x=q.getX()-camera.x+margin,y=q.getY()-camera.y+margin,z=q.getZ()-camera.z+margin,sz=1-2*margin;
                        for(int[] face:FACES)for(int point:face)v.addVertex(matrix,(float)(x+sz*(point&1)),(float)(y+sz*((point>>1)&1)),(float)(z+sz*((point>>2)&1))).setColor(color);
                    }
                }
            });pose.popPose();
        });
    }
    private static final int[][] FACES={{0,2,3,1},{4,5,7,6},{0,4,6,2},{1,3,7,5},{0,1,5,4},{2,6,7,3}};
    static void cancel(){HamClient.send("cancel_preview","");preview=null;}
    static void tick(Minecraft mc){
        var mapping=net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(mc.options.keyAttack);
        boolean down=mapping.getValue()>=0&&mc.isWindowActive()&&(mapping.getType()==com.mojang.blaze3d.platform.InputConstants.Type.MOUSE?GLFW.glfwGetMouseButton(mc.getWindow().handle(),mapping.getValue())==GLFW.GLFW_PRESS:mc.options.keyAttack.isDown());
        if(down&&!wasAttack&&preview!=null&&preview.active()&&(mc.hitResult==null||mc.hitResult.getType()!=HitResult.Type.BLOCK))cancel();
        wasAttack=down;
    }
}
