package radio.client;

import com.google.gson.*;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.*;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
import net.minecraft.client.*;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import radio.*;
import java.io.IOException;
import java.nio.file.*;
import net.fabricmc.loader.api.FabricLoader;

public final class HamClient implements ClientModInitializer {
    static KeyMapping PTT,CW,CW_DIT,CW_DAH;
    static final RadioAudio AUDIO=new RadioAudio();
    static boolean microphone;
    private static boolean wasHeld, wasMorse;
    private static int ticks;
    private static int cadence;
    private static boolean lastSpecOpen;
    private static boolean listen;
    static boolean cwAllowed;
    static boolean cwKeyboard;
    static void send(String op,String value){if(ClientPlayNetworking.canSend(Packets.Control.TYPE))ClientPlayNetworking.send(new Packets.Control(op,value));}
    static final Path MON=FabricLoader.getInstance().getConfigDir().resolve("hamradio-tx-monitor.txt");
    static void toggleMonitor(){
        boolean on=AUDIO.monitor=!AUDIO.monitor;
        Thread.ofVirtual().start(()->{try{if(on)Files.writeString(MON,"enabled\n");else Files.deleteIfExists(MON);}catch(IOException ignored){}});
    }
    static boolean cwEvent(net.minecraft.client.input.KeyEvent event,boolean down){
        if(!CW.matches(event)||!cwAllowed&&down)return false;
        cwKeyboard=down;CwKeyer.keyboard(down);return true;
    }
    static final Path PREF=FabricLoader.getInstance().getConfigDir().resolve("hamradio-mic-opt-in.txt");
    static void setMicrophone(boolean enabled){microphone=enabled;if(!enabled)AUDIO.capture(false);
        Thread.ofVirtual().start(()->{try{if(enabled){Files.createDirectories(PREF.getParent());Files.writeString(PREF,"enabled\n");}else Files.deleteIfExists(PREF);}catch(IOException ignored){}});
    }
    @Override public void onInitializeClient(){
        microphone=Files.isRegularFile(PREF);AUDIO.monitor=Files.isRegularFile(MON);AudioSettings.load();ClientPrefs.load();SstvClient.init();
        var cat=KeyMapping.Category.register(HamRadio.id("controls"));
        PTT=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.hamradio.ptt",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_B,cat));
        CW=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.hamradio.cw",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_N,cat));
        CW_DIT=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.hamradio.cw_dit",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_Z,cat));
        CW_DAH=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.hamradio.cw_dah",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_X,cat));
        AntennaPreview.init();SkyCorners.init();WaveVision.init();MeteorVision.init();AuroraView.init();BroadcastAudio.init();SondeView.init();
        ClientPlayNetworking.registerGlobalReceiver(Packets.Placement.TYPE,(packet,ctx)->AntennaPreview.preview=packet.active()?packet:null);
        BlockEntityRendererRegistry.register(HamRadio.DEVICE,DockRenderer::new);
        ClientPlayNetworking.registerGlobalReceiver(Packets.State.TYPE,(s,ctx)->{
            var client=ctx.client();JsonElement root=JsonParser.parseString(s.json());
            if(s.op().equals("channel_state")){
                var j=root.getAsJsonObject();AUDIO.overload=j.has("overload")?j.get("overload").getAsDouble():0;AUDIO.nb=j.has("nb")&&j.get("nb").getAsBoolean();AUDIO.channel(new RadioAudio.Channel(j.get("active").getAsBoolean(),j.get("open").getAsBoolean(),j.has("txNoise")&&j.get("txNoise").getAsBoolean(),j.get("mode").getAsInt(),j.get("hz").getAsLong(),j.get("storm").getAsDouble(),j.get("flash").getAsDouble(),j.get("noise").getAsDouble(),System.nanoTime(),j.has("pitch")?j.get("pitch").getAsInt():700,j.has("bandwidth")?j.get("bandwidth").getAsInt():500));return;
            }
            if(s.op().equals("relay_tail")){AUDIO.relayTail(root.getAsJsonObject().get("frames").getAsInt());return;}
            if(s.op().equals("qso")){if(client.gui.screen() instanceof RadioPanel p)p.updateQso(root.getAsJsonObject());return;}
            if(s.op().equals("meteor_sky")){MeteorVision.update(client,root);return;}
            if(s.op().equals("sweep")){var o=root.getAsJsonObject();if(client.gui.screen() instanceof AnalyzerScreen q)q.update(o);else client.gui.setScreen(new AnalyzerScreen(o));return;}
            if(s.op().equals("vna")){var o=root.getAsJsonObject();if(client.gui.screen() instanceof VnaScreen q)q.update(o);else client.gui.setScreen(new VnaScreen(o));return;}
            if(s.op().equals("aurora")){AuroraView.update(client,root.getAsJsonObject());return;}
            if(s.op().equals("sonde")){SondeView.update(client,root.getAsJsonObject());return;}
            if(s.op().equals("bcast")){BroadcastAudio.update(client,root.getAsJsonObject());return;}
            if(WaveVision.handle(client,s.op(),root))return;
            if(s.op().equals("sky")){SkyCorners.latest=System.nanoTime();if(root.isJsonNull())SkyCorners.target=null;else{JsonObject q=root.getAsJsonObject();double a=Math.toRadians(q.get("az").getAsDouble()),e=Math.toRadians(q.get("el").getAsDouble());SkyCorners.target=new net.minecraft.world.phys.Vec3(Math.sin(a)*Math.cos(e),Math.sin(e),-Math.cos(a)*Math.cos(e));}return;}
            JsonObject data=root.getAsJsonObject();
            if(s.op().equals("personal_open")){client.gui.setScreen(new PersonalScreen(data));return;}
            if(s.op().equals("personal")){if(client.gui.screen() instanceof PersonalScreen p)p.update(data);return;}
            if(s.op().equals("open"))client.gui.setScreen(new RadioPanel(data));
            else if(client.gui.screen() instanceof RadioPanel p){if(s.op().equals("closed")){client.gui.setScreen(null);if(client.player!=null)client.player.sendOverlayMessage(Component.literal("电台、手咪或端点已不可用。"));}else p.update(data);}
        });
        ClientPlayNetworking.registerGlobalReceiver(Packets.ChannelFrame.TYPE,(p,ctx)->{if(ctx.client().gui.screen() instanceof RadioPanel||hasRadio(ctx.client()))AUDIO.play(p);});
        ClientPlayNetworking.registerGlobalReceiver(Packets.Audio.TYPE,(p,ctx)->{if(ctx.client().gui.screen() instanceof RadioPanel||hasRadio(ctx.client()))AUDIO.play(p);});
        ClientPlayNetworking.registerGlobalReceiver(Packets.TailPlay.TYPE,(p,ctx)->AUDIO.tail(p.pcm()));
        ClientPlayConnectionEvents.DISCONNECT.register((handler,client)->{WaveVision.stop(client);MeteorVision.clear();AuroraView.clear();BroadcastAudio.stop();SondeView.clear();AUDIO.stop();AUDIO.overload=0;AUDIO.nb=false;AUDIO.tap.setActive(false,0,-130);SstvClient.cancel();SstvClient.rxEnabled=false;CwKeyer.arm(false);AntennaPreview.preview=null;SkyCorners.target=null;wasHeld=wasMorse=false;});
        ClientTickEvents.END_CLIENT_TICK.register(HamClient::tick);
    }
    private static boolean key(Minecraft mc,KeyMapping map){
        var k=KeyMappingHelper.getBoundKeyOf(map);if(k.getValue()<0||!mc.isWindowActive())return false;
        long h=mc.getWindow().handle();if(k.getType()==InputConstants.Type.MOUSE)return GLFW.glfwGetMouseButton(h,k.getValue())==GLFW.GLFW_PRESS;
        if(k.getType()==InputConstants.Type.KEYSYM)return GLFW.glfwGetKey(h,k.getValue())==GLFW.GLFW_PRESS;
        for(int n=GLFW.GLFW_KEY_SPACE;n<=GLFW.GLFW_KEY_LAST;n++)if(GLFW.glfwGetKey(h,n)==GLFW.GLFW_PRESS&&GLFW.glfwGetKeyScancode(n)==k.getValue())return true;
        return false;
    }
    static boolean hasRadio(Minecraft m){return m.player!=null&&(HamRadio.isPortable(m.player.getMainHandItem())||HamRadio.isPortable(m.player.getOffhandItem()));}
    private static org.lwjgl.glfw.GLFWDropCallback dropCallback,previousDropCallback;
    private static boolean dropInstalled;
    /** Registers a chained GLFW file-drop callback (strong reference retained for native lifetime safety). */
    private static void installDrop(Minecraft mc){
        if(dropInstalled||mc.getWindow()==null)return;
        long handle=mc.getWindow().handle();
        dropCallback=org.lwjgl.glfw.GLFWDropCallback.create((window,count,names)->{
            boolean handled=false;
            try{
                if(count>0&&mc.gui.screen() instanceof RadioPanel panel){
                    for(int i=0;i<Math.min(count,8);i++){
                        String name=org.lwjgl.glfw.GLFWDropCallback.getName(names,i);
                        if(name!=null&&name.matches("(?i).+\\.(png|jpe?g|bmp|gif)$")){
                            panel.receiveDroppedImage(java.nio.file.Path.of(name));handled=true;break;
                        }
                    }
                }
            }catch(Exception ignored){}
            var prev=previousDropCallback;
            if(!handled&&prev!=null)prev.invoke(window,count,names);
        });
        previousDropCallback=org.lwjgl.glfw.GLFW.glfwSetDropCallback(handle,dropCallback);
        dropInstalled=true;
    }
    private static radio.RadioCatalog.Mode safeMode(String s){try{return radio.RadioCatalog.Mode.valueOf(s);}catch(Exception e){return null;}}
    private static void tick(Minecraft mc){
        installDrop(mc);
        AntennaPreview.tick(mc);AuroraView.tick(mc);BroadcastAudio.tick(mc);ticks++;
        boolean ptt=false;var panel=mc.gui.screen() instanceof RadioPanel p?p:null;
        boolean held=mc.gui.screen()==null&&hasRadio(mc);
        boolean listening=held||panel!=null;
        boolean specOpen=panel!=null&&panel.spectrumViewOpen();
        if((panel!=null||SstvClient.active||CwKeyer.textActive())&&(ticks%20==0||specOpen!=lastSpecOpen))send("heartbeat",specOpen?"1":"0");
        lastSpecOpen=specOpen;
        AUDIO.tap.setActive(specOpen,panel!=null?panel.frequency("activeHz"):0,panel!=null?panel.real("noise"):-130);
        radio.RadioCatalog.Mode pm=panel!=null&&panel.radio()?safeMode(panel.str("mode")):null;
        AUDIO.tap.setSynth(specOpen&&panel.bool("keyed")&&(pm==radio.RadioCatalog.Mode.FT8||pm==radio.RadioCatalog.Mode.APRS),pm,false);
        if(listening!=listen||listening&&ticks%12==0){send("audio_listen",listening?"on":"off");if(!listening)AUDIO.stop();listen=listening;}
        if(panel!=null&&panel.canKey())ptt=(microphone&&panel.isVoiceMode())&&key(mc,PTT);
        if(held)ptt=microphone&&key(mc,PTT);
        boolean canSstv=panel!=null&&panel.sstvTxReady();
        // Only auto-cancel on signal loss while the radio panel is open; closing the panel keeps SSTV sending.
        if(panel!=null&&!canSstv&&SstvClient.active){SstvClient.cancel();SstvClient.txStatus="发射已停：检查模式、天线和供电";}
        SstvClient.rxEnabled=SstvClient.rxWanted;
        SstvClient.rxMode=panel==null?-1:panel.sstvRxMode();
        boolean sstv=SstvClient.active;
        boolean cwManualAllowed=panel!=null&&panel.canKey()&&panel.str("mode").equals("CW");
        int km=cwManualAllowed?panel.num("keyerMode"):0;
        CwKeyer.keyerMode(km);CwKeyer.paddleWpm=ClientPrefs.cwWpm;
        CwKeyer.paddleKey(0,cwManualAllowed&&km>0&&key(mc,CW_DIT));
        CwKeyer.paddleKey(1,cwManualAllowed&&km>0&&key(mc,CW_DAH));
        cwAllowed=cwManualAllowed||CwKeyer.textActive();
        CwKeyer.arm(cwAllowed);
        if(cwManualAllowed){boolean raw=key(mc,CW);if(raw!=cwKeyboard){cwKeyboard=raw;CwKeyer.keyboard(raw);}}
        else cwKeyboard=false;
        byte[] cwFrame=cwAllowed?CwKeyer.poll():null;
        boolean cw=cwFrame!=null||cwAllowed&&CwKeyer.active();
        boolean keyed=ptt||sstv||cw;
        if(keyed){if(!wasHeld||wasMorse!=cw||ticks%4==0)send(cw?"cw":"ptt",cw?"stream":!wasHeld?"":"hold");}
        else if(wasHeld)send("release","");
        AUDIO.capture(ptt&&!sstv&&!cw&&!CwKeyer.textActive());
        int count=++cadence%2==0?2:3;
        if(keyed&&ClientPlayNetworking.canSend(Packets.Voice.TYPE))for(int i=0;i<(sstv||cw?count:5);i++){
            byte[] b=sstv?SstvClient.poll():cw?(i==0?cwFrame:CwKeyer.poll()):AUDIO.poll();
            if(b==null){if(cw&&i==0)continue;break;}
            if(sstv&&AUDIO.monitor)AUDIO.monitorFrame(b);
            AUDIO.tap.pushTx(b);
            ClientPlayNetworking.send(new Packets.Voice(b));
        }
        if(AUDIO.failure!=null){if(mc.player!=null)mc.player.sendOverlayMessage(Component.literal(AUDIO.failure));AUDIO.failure=null;}
        wasHeld=keyed;wasMorse=cw;
    }
}
