package io.github.dbdjb100cmyk.easykingdoms.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.dbdjb100cmyk.easykingdoms.WarManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** MCA archers' arrows skip villagers; enemy guards must be hittable. Priority: applied after MCA. */
@Mixin(value = AbstractArrow.class, priority = 1500)
abstract class ArrowMixin {
    @ModifyReturnValue(method = "canHitEntity", at = @At("RETURN"))
    private boolean easykingdoms$hitEnemies(boolean original, Entity target) {
        Entity owner = ((AbstractArrow) (Object) this).getOwner();
        return original || owner != null && target.isAlive() && WarManager.isWarEnemy(owner, target);
    }
}
