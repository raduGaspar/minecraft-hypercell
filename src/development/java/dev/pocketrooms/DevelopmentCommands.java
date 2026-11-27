package dev.pocketrooms;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

public final class DevelopmentCommands implements ModInitializer {
    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) ->
            dispatcher.register(Commands.literal("hypercell")
                .then(Commands.literal("give_gateway").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                    .executes(context -> {
                        var source = context.getSource();
                        if (!source.getPlayerOrException().addItem(new ItemStack(PocketRooms.DOORWAY))) {
                            source.sendFailure(Component.translatable("message.pocket_rooms.inventory_full"));
                            return 0;
                        }
                        return 1;
                    }))
                .then(Commands.literal("reset").requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
                    .executes(context -> {
                        context.getSource().sendFailure(Component.translatable("message.pocket_rooms.reset_confirm"));
                        return 0;
                    })
                    .then(Commands.literal("confirm").executes(context -> PocketRooms.startReset(context.getSource()))))));
    }
}
