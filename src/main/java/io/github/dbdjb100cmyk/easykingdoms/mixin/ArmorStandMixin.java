package io.github.dbdjb100cmyk.easykingdoms.mixin;

import io.github.dbdjb100cmyk.easykingdoms.WarManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.decoration.ArmorStand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** War flags lose health instead of breaking like normal armor stands. */
@Mixin(ArmorStand.class)
abstract class ArmorStandMixin {
    @Inject(method = "hurtServer", at = @At("HEAD"), cancellable = true)
    private void easykingdoms$hitFlag(ServerLevel level, DamageSource source, float damage,
                                      CallbackInfoReturnable<Boolean> cir) {
        Boolean counted = WarManager.hitFlag((ArmorStand) (Object) this, source, damage);
        if (counted != null) cir.setReturnValue(counted);
    }
}
