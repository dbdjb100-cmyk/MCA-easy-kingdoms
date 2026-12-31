package io.github.dbdjb100cmyk.easykingdoms.mixin;

import io.github.dbdjb100cmyk.easykingdoms.SlaveTrade;
import net.conczin.mca.entity.VillagerEntityMCA;
import net.conczin.mca.item.MatchmakersRingItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Nobody can be matched while a captive is close enough to be picked. */
@Mixin(MatchmakersRingItem.class)
abstract class MatchmakersRingItemMixin {
    @Inject(method = "handle", at = @At("HEAD"), cancellable = true)
    private void easykingdoms$captives(ServerPlayer player, VillagerEntityMCA villager,
                                       CallbackInfoReturnable<InteractionResult> cir) {
        boolean captiveNear = !villager.level().getEntitiesOfClass(VillagerEntityMCA.class,
                villager.getBoundingBox().inflate(6), SlaveTrade::isUnfree).isEmpty();
        if (captiveNear) cir.setReturnValue(InteractionResult.FAIL);
    }
}
