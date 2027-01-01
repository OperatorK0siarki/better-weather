package dev.betterweather.mixin;

import dev.betterweather.Rooted;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BambooStalkBlock.class)
public class BambooMixin {
    @Inject(method = "canSurvive", at = @At("HEAD"), cancellable = true)
    private void betterweather$carried(BlockState state, LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (Rooted.carried(level, pos)) cir.setReturnValue(true);
    }
}
