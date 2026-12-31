package io.github.dbdjb100cmyk.easykingdoms.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.dbdjb100cmyk.easykingdoms.Spouses;
import net.conczin.mca.entity.VillagerEntityMCA;
import net.conczin.mca.item.WeddingRingItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import org.spongepowered.asm.mixin.Mixin;

/** Lets a Monarch marry again. */
@Mixin(WeddingRingItem.class)
abstract class WeddingRingItemMixin {
    @WrapMethod(method = "handle")
    private InteractionResult easykingdoms$anotherSpouse(ServerPlayer player, VillagerEntityMCA villager,
                                                         Operation<InteractionResult> original) {
        return Spouses.marry(player, villager, () -> original.call(player, villager));
    }
}
