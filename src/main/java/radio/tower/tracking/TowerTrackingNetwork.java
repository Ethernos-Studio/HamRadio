package radio.tower.tracking;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import radio.HamRadio;

public final class TowerTrackingNetwork {
   private TowerTrackingNetwork() {
   }

   static void registerServer() {
      PayloadTypeRegistry.serverboundPlay().register(TowerTrackingNetwork.Action.TYPE, TowerTrackingNetwork.Action.CODEC);
      PayloadTypeRegistry.clientboundPlay().register(TowerTrackingNetwork.State.TYPE, TowerTrackingNetwork.State.CODEC);
      ServerPlayNetworking.registerGlobalReceiver(
         TowerTrackingNetwork.Action.TYPE, (packet, context) -> TowerTrackingService.onAction(context.player(), packet.op(), packet.noradId())
      );
   }

   public record Action(String op, int noradId) implements CustomPacketPayload {
      public static final Type<TowerTrackingNetwork.Action> TYPE = new Type(HamRadio.id("tower_tracking_action"));
      public static final StreamCodec<RegistryFriendlyByteBuf, TowerTrackingNetwork.Action> CODEC = StreamCodec.of((b, p) -> {
         b.writeUtf(p.op(), 16);
         b.writeVarInt(p.noradId());
      }, b -> new TowerTrackingNetwork.Action(b.readUtf(16), b.readVarInt()));

      public Type<? extends CustomPacketPayload> type() {
         return TYPE;
      }
   }

   public record State(String json) implements CustomPacketPayload {
      public static final Type<TowerTrackingNetwork.State> TYPE = new Type(HamRadio.id("tower_tracking_state"));
      public static final StreamCodec<RegistryFriendlyByteBuf, TowerTrackingNetwork.State> CODEC = StreamCodec.of(
         (b, p) -> b.writeUtf(p.json(), 32768), b -> new TowerTrackingNetwork.State(b.readUtf(32768))
      );

      public Type<? extends CustomPacketPayload> type() {
         return TYPE;
      }
   }
}
