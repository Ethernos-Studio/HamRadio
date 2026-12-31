package radio.tower.rotator.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider.Context;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer.CrumblingOverlay;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import radio.HamRadio;
import radio.tower.rotator.TowerAntennaType;
import radio.tower.rotator.TowerRotatorBlockEntity;
import radio.tower.rotator.TowerRotatorBlocks;

public final class TowerRotatorRenderer implements BlockEntityRenderer<TowerRotatorBlockEntity, TowerRotatorRenderer.State> {
   private final ItemModelResolver items;

   public TowerRotatorRenderer(Context context) {
      this.items = context.itemModelResolver();
   }

   public TowerRotatorRenderer.State createRenderState() {
      return new TowerRotatorRenderer.State();
   }

   public void extractRenderState(TowerRotatorBlockEntity be, TowerRotatorRenderer.State state, float partialTick, Vec3 camera, CrumblingOverlay breaking) {
      BlockEntityRenderState.extractBase(be, state, breaking);
      state.az = (float)be.actualAz();
      state.antenna.clear();
      TowerAntennaType type = be.antennaType();
      state.scale = type == null ? 1.0F : type.renderScale();
      if (type != null && be.getLevel() != null) {
         Item item = TowerRotatorBlocks.antennaItem(type);
         if (item != null) {
            ItemStack stack = new ItemStack(item);
            stack.set(DataComponents.ITEM_MODEL, HamRadio.id(type.mountedItemModel()));
            this.items.updateForTopItem(state.antenna, stack, ItemDisplayContext.NONE, be.getLevel(), null, 0);
         }
      }
   }

   public void submit(TowerRotatorRenderer.State state, PoseStack pose, SubmitNodeCollector nodes, CameraRenderState camera) {
      if (!state.antenna.isEmpty()) {
         pose.pushPose();
         pose.translate(0.5, 1.75, 0.5);
         pose.mulPose(Axis.YP.rotationDegrees(-state.az));
         pose.scale(state.scale, state.scale, state.scale);
         state.antenna.submit(pose, nodes, state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
         pose.popPose();
      }
   }

   public boolean shouldRenderOffScreen() {
      return false;
   }

   public int getViewDistance() {
      return 96;
   }

   public static final class State extends BlockEntityRenderState {
      final ItemStackRenderState antenna = new ItemStackRenderState();
      float az;
      float scale = 1.0F;
   }
}
