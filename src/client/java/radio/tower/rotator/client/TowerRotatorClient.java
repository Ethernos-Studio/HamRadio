package radio.tower.rotator.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
import net.minecraft.client.Minecraft;
import radio.tower.rotator.TowerRotatorBlocks;
import radio.tower.rotator.TowerRotatorNetwork;

public final class TowerRotatorClient implements ClientModInitializer {
   public void onInitializeClient() {
      BlockEntityRendererRegistry.register(TowerRotatorBlocks.ROTATOR_TYPE, TowerRotatorRenderer::new);
      ClientPlayNetworking.registerGlobalReceiver(TowerRotatorNetwork.View.TYPE, (view, context) -> {
         Minecraft client = context.client();
         if (view.open()) {
            client.gui.setScreen(new TowerRotatorScreen(view));
         } else if (client.gui.screen() instanceof TowerRotatorScreen screen && screen.matches(view)) {
            screen.update(view);
         }
      });
   }
}
