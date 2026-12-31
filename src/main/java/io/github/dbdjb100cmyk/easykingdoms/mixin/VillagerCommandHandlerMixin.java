package io.github.dbdjb100cmyk.easykingdoms.mixin;

import io.github.dbdjb100cmyk.easykingdoms.SlaveTrade;
import net.conczin.mca.entity.interaction.VillagerCommandHandler;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Refuses the orders a captive must not be given. */
@Mixin(VillagerCommandHandler.class)
abstract class VillagerCommandHandlerMixin {
    @Inject(method = "handle", at = @At("HEAD"), cancellable = true)
    private void easykingdoms$captives(ServerPlayer player, String command, CallbackInfoReturnable<Boolean> cir) {
        var villager = ((EntityCommandHandlerAccessor) this).easykingdoms$entity();
        if (!SlaveTrade.isUnfree(villager)) return;
        boolean never = command.startsWith("procreate") || command.startsWith("adopt")
                || command.startsWith("professions");
        if (never || !SlaveTrade.mayCommand(player, villager)) cir.setReturnValue(true);
    }
}
