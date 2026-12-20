package radio.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import java.io.IOException;
import java.nio.file.*;

final class AudioSettings {
    record Values(double attack,double release,double maxGain,double noise,String keyInput,double keyThreshold){}
    static volatile Values SETTINGS=new Values(8,220,6,.003,"",.12);
    static void load(){
        Thread.ofVirtual().name("hamradio-audio-settings").start(()->{
            Path path=FabricLoader.getInstance().getConfigDir().resolve("hamradio-audio.json");
            try{
                var gson=new GsonBuilder().setPrettyPrinting().create();
                if(!Files.exists(path)){Files.writeString(path,gson.toJson(SETTINGS));return;}
                var root=new Gson().fromJson(Files.readString(path),com.google.gson.JsonObject.class);
                double attack=number(root,"attack",8,1,150),release=number(root,"release",220,20,1500),gain=number(root,"maxGain",6,1,16),noise=number(root,"noise",.003,0,.03);
                String key=root.has("keyInput")?root.get("keyInput").getAsString():"";
                SETTINGS=new Values(attack,release,gain,noise,key,number(root,"keyThreshold",.12,.002,.9));
            }catch(IOException|RuntimeException ignored){}
        });
    }
    private static double number(com.google.gson.JsonObject o,String key,double fallback,double min,double max){
        double n=o.has(key)?o.get(key).getAsDouble():fallback;return Double.isFinite(n)?Math.clamp(n,min,max):fallback;
    }
    private AudioSettings(){}
}
