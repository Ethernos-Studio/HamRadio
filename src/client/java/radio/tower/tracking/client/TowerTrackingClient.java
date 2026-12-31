package radio.tower.tracking.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import radio.tower.tracking.TowerTrackingNetwork;

public final class TowerTrackingClient implements ClientModInitializer {
   public void onInitializeClient() {
      ClientPlayNetworking.registerGlobalReceiver(TowerTrackingNetwork.State.TYPE, (packet, context) -> {
         Minecraft client = context.client();
         client.execute(() -> {
            try {
               JsonObject json = JsonParser.parseString(packet.json()).getAsJsonObject();
               boolean open = json.has("open") && json.get("open").getAsBoolean();
               if (open) {
                  if (client.gui.screen() instanceof SatelliteTrackerScreen screen) {
                     screen.update(json);
                  } else {
                     client.gui.setScreen(new SatelliteTrackerScreen(json));
                  }
               } else if (client.gui.screen() instanceof SatelliteTrackerScreen screen) {
                  screen.update(json);
               }
            } catch (RuntimeException var7) {
            }
         });
      });
   }
}
