package radio.tower.tracking;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;

public final class TowerTracking {
   private static boolean registered;

   private TowerTracking() {
   }

   public static void register() {
      if (!registered) {
         registered = true;
         TowerTrackingNetwork.registerServer();
         TowerTrackingService.register();
         CommandRegistrationCallback.EVENT
            .register((CommandRegistrationCallback)(dispatcher, registryAccess, environment) -> TowerTrackingCommands.register(dispatcher));
      }
   }
}
