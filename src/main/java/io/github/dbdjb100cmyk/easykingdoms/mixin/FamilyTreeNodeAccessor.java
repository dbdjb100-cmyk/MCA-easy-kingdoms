package io.github.dbdjb100cmyk.easykingdoms.mixin;

import net.conczin.mca.entity.ai.relationship.RelationshipState;
import net.conczin.mca.server.world.data.FamilyTreeNode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.UUID;

/** Lets one side of a marriage be changed without touching the other. */
@Mixin(FamilyTreeNode.class)
public interface FamilyTreeNodeAccessor {
    @Accessor("partner")
    void easykingdoms$setPartner(UUID partner);

    @Accessor("relationshipState")
    void easykingdoms$setState(RelationshipState state);
}
