package io.github.dbdjb100cmyk.easykingdoms.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.dbdjb100cmyk.easykingdoms.SlaveTrade;
import net.conczin.mca.entity.VillagerEntityMCA;
import net.conczin.mca.server.world.data.villageComponents.VillageMarriageManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** Villages do not marry off their captives either. */
@Mixin(VillageMarriageManager.class)
abstract class VillageMarriageManagerMixin {
    @ModifyExpressionValue(method = "marry", at = @At(value = "INVOKE",
            target = "Lnet/conczin/mca/server/world/data/Village;getResidents(Lnet/minecraft/server/level/ServerLevel;)Ljava/util/List;"))
    private List<VillagerEntityMCA> easykingdoms$withoutCaptives(List<VillagerEntityMCA> residents) {
        return residents.stream().filter(villager -> !SlaveTrade.isUnfree(villager)).toList();
    }
}
