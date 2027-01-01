package radio.client;

import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.JukeboxPlayable;
import net.minecraft.world.item.JukeboxSong;

/** 广播站接收：当收音机调到广播频率且信号可用时，客户端循环播放对应唱片音乐。 */
final class BroadcastAudio {
    private static String currentDisc = "";
    private static long startedTick;
    private static SimpleSoundInstance playing;

    private BroadcastAudio() {}

    static void init() {}

    static void update(Minecraft client, JsonObject root) {
        String disc = root.has("disc") && !root.get("disc").isJsonNull() ? root.get("disc").getAsString() : "";
        if (!disc.equals(currentDisc)) {
            stop();
            currentDisc = disc;
            startedTick = client.level != null ? client.level.getGameTime() : 0;
            if (!disc.isEmpty()) play(client, disc);
        } else if (!disc.isEmpty() && playing != null && !client.getSoundManager().isActive(playing)) {
            play(client, disc); // 曲目播完且仍在接收 → 循环
        }
    }

    private static void play(Minecraft client, String disc) {
        try {
            var ref = BuiltInRegistries.ITEM.get(Identifier.parse(disc));
            if (ref.isEmpty()) return;
            var stack = new ItemStack(ref.get().value());
            var jp = stack.get(net.minecraft.core.component.DataComponents.JUKEBOX_PLAYABLE);
            if (jp == null) return;
            var song = jp.song().value();
            playing = SimpleSoundInstance.forMusic(song.soundEvent().value());
            client.getSoundManager().play(playing);
        } catch (RuntimeException ignored) {
            playing = null;
        }
    }

    static void tick(Minecraft client) {
        if (playing != null && currentDisc.isEmpty()) stop();
    }

    static void stop() {
        if (playing != null) {
            Minecraft.getInstance().getSoundManager().stop(playing);
            playing = null;
        }
        currentDisc = "";
    }
}
