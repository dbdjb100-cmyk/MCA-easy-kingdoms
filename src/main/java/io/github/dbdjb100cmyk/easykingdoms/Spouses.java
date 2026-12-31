package io.github.dbdjb100cmyk.easykingdoms;

import io.github.dbdjb100cmyk.easykingdoms.mixin.FamilyTreeNodeAccessor;
import net.conczin.mca.entity.VillagerEntityMCA;
import net.conczin.mca.entity.ai.relationship.RelationshipState;
import net.conczin.mca.resources.Rank;
import net.conczin.mca.resources.Tasks;
import net.conczin.mca.server.world.data.FamilyTreeNode;
import net.conczin.mca.server.world.data.PlayerSaveData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Util;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Several spouses. MCA remembers only one partner per person. Every spouse keeps pointing at
 * the player, and the player points at whichever spouse they are dealing with right now.
 */
public final class Spouses {
    /** Wraps the wedding ring: where the player is Monarch, being married is no obstacle. */
    public static InteractionResult marry(ServerPlayer player, VillagerEntityMCA villager,
                                          Supplier<InteractionResult> ring) {
        PlayerSaveData data = PlayerSaveData.get(player);
        boolean monarch = villager.getResidency().getHomeVillage()
                .map(village -> Tasks.getRank(village, player) == Rank.MONARCH)
                .orElse(false);
        if (!WarConfig.instance.multipleSpouses || !data.isMarried() || !monarch) return ring.get();

        FamilyTreeNode me = data.getFamilyEntry();
        UUID oldPartner = me.partner();
        RelationshipState oldState = me.getRelationshipState();
        // Looks single for the moment, so MCA does not end the earlier marriage
        point(data, Util.NIL_UUID, RelationshipState.SINGLE);
        InteractionResult result = ring.get();
        if (result != InteractionResult.CONSUME) point(data, oldPartner, oldState);
        return result;
    }

    /** Before dealing with one of their spouses, the player points at that one. */
    static void visit(ServerPlayer player, Entity other) {
        if (!WarConfig.instance.multipleSpouses
                || !(other instanceof VillagerEntityMCA || other instanceof Player)) return;
        PlayerSaveData data = PlayerSaveData.get(player);
        FamilyTreeNode me = data.getFamilyEntry();
        // An engagement to somebody else stays as it is
        if (!me.getRelationshipState().isMarried() && me.getRelationshipState() != RelationshipState.SINGLE
                && me.getRelationshipState() != RelationshipState.WIDOW) return;
        if (me.partner().equals(other.getUUID()) && me.getRelationshipState().isMarried()) return;

        boolean marriedToMe = data.getFamilyTree().getOrEmpty(other.getUUID())
                .filter(node -> node.getRelationshipState().isMarried() && node.partner().equals(player.getUUID()))
                .isPresent();
        if (marriedToMe) {
            point(data, other.getUUID(), other instanceof Player
                    ? RelationshipState.MARRIED_TO_PLAYER : RelationshipState.MARRIED_TO_VILLAGER);
        }
    }

    private static void point(PlayerSaveData data, UUID partner, RelationshipState state) {
        FamilyTreeNodeAccessor me = (FamilyTreeNodeAccessor) (Object) data.getFamilyEntry();
        me.easykingdoms$setPartner(partner);
        me.easykingdoms$setState(state);
        data.getFamilyTree().setDirty();
    }
}
