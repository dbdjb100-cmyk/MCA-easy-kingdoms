package io.github.dbdjb100cmyk.easykingdoms.mixin;

import io.github.dbdjb100cmyk.easykingdoms.SlaveTrade;
import net.conczin.mca.entity.VillagerEntityMCA;
import net.conczin.mca.item.RelationshipItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No bouquet or ring for somebody who is not free to say no. */
@Mixin(RelationshipItem.class)
abstract class RelationshipItemMixin {
    @Inject(method = "validate", at = @At("HEAD"), cancellable = true)
    private void easykingdoms$captives(ServerPlayer player, VillagerEntityMCA villager,
                                       CallbackInfoReturnable<InteractionResult> cir) {
        if (SlaveTrade.isUnfree(villager)) cir.setReturnValue(InteractionResult.FAIL);
    }
}
