package io.github.dbdjb100cmyk.easykingdoms.mixin;

import io.github.dbdjb100cmyk.easykingdoms.WarManager;
import net.conczin.mca.entity.ai.brain.sensor.GuardEnemiesSensor;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/** Tells MCA's guard AI that war enemies are targets too. */
@Mixin(GuardEnemiesSensor.class)
abstract class GuardEnemiesSensorMixin {
    @Inject(method = "getPriority", at = @At("HEAD"), cancellable = true)
    private static void easykingdoms$warEnemies(LivingEntity entity, LivingEntity guard, Optional<Player> followed,
                                                Optional<Integer> configured, CallbackInfoReturnable<Integer> cir) {
        if (guard != null && WarManager.isWarEnemy(guard, entity)) {
            // People first, the flag when nobody is around
            cir.setReturnValue(entity instanceof ArmorStand ? 8 : 11);
        }
    }
}
