package radio.tower;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

final class TowerCommands {
   private TowerCommands() {
   }

   static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
      dispatcher.register(
         (LiteralArgumentBuilder)Commands.literal("hamradio_tower")
            .then(Commands.literal("check").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(context -> {
               BlockPos pos = BlockPosArgument.getLoadedBlockPos(context, "pos");
               ServerLevel level = ((CommandSourceStack)context.getSource()).getLevel();
               TowerReport report = TowerStructure.check(level, pos);
               ((CommandSourceStack)context.getSource()).sendSuccess(() -> Component.literal("[HamRadio Tower] " + report.summary()), false);
               return report.complete() ? 1 : 0;
            })))
      );
   }
}
