package dev.pocketrooms.mixin;

import dev.pocketrooms.PocketRooms;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeResolver;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BiomeManager.class)
abstract class BiomeManagerMixin {
    @Shadow @Final private BiomeResolver noiseBiomeSource;

    @Inject(method = "getBiome(III)Lnet/minecraft/core/Holder;", at = @At("HEAD"), cancellable = true)
    private void getPocketBiome(int x, int y, int z, CallbackInfoReturnable<Holder<Biome>> result) {
        if (noiseBiomeSource instanceof Level level && PocketRooms.isPocketDimension(level.dimension())) {
            // Vanilla picks from nearby biome cells to soften borders. Rooms need their exact cell.
            result.setReturnValue(noiseBiomeSource.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z)));
        }
    }
}
