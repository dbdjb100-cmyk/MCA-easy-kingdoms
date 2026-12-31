package io.github.dbdjb100cmyk.easykingdoms.mixin;

import net.conczin.mca.entity.interaction.EntityCommandHandler;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Which villager a command is about. */
@Mixin(EntityCommandHandler.class)
public interface EntityCommandHandlerAccessor {
    @Accessor("entity")
    Entity easykingdoms$entity();
}
