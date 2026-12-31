package io.github.dbdjb100cmyk.easykingdoms;

import net.conczin.mca.server.world.data.Village;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What enemy and neutral players may not do inside owned villages. */
final class Protection {
    private record Zone(String key, String dimension, Village village, String owner) {}

    private enum Action { BREAK, BUILD, INTERACT }

    private static List<Zone> zones = List.of();
    private static KingdomBook kingdoms;
    private static final Map<UUID, Long> LAST_MESSAGE = new HashMap<>();

    /** Once a second: where are the owned villages? */
    static void tick(MinecraftServer server) {
        kingdoms = Kingdoms.get(server).book;
        List<Zone> found = new java.util.ArrayList<>();
        Settlements.get(server).entries().forEach((key, entry) ->
                KingdomCommands.villageByKey(server, key).ifPresent(village -> found.add(
                        new Zone(key, key.substring(0, key.lastIndexOf('#')), village, entry.owner()))));
        zones = found;
    }

    private static String relation(Zone zone, Player player) {
        return kingdoms.relation(zone.owner, player.getUUID().toString(), WarConfig.instance.defaultRelation);
    }

    /** Guards of this settlement attack the player. */
    static boolean isHostileVisitor(String settlement, ServerPlayer player) {
        for (Zone zone : zones) {
            if (zone.key.equals(settlement)) {
                return zone.village.isWithinBorder(player.blockPosition(), WarConfig.instance.protectionMargin)
                        && relation(zone, player).equals("enemy")
                        && !WarManager.fightsAgainst(player.getUUID(), settlement);
            }
        }
        return false;
    }

    private static boolean allowed(Level level, Player player, BlockPos pos, Action action) {
        // The client does not know the rules, the server decides
        if (level.isClientSide() || player.isCreative() || player.isSpectator()) return true;
        String dimension = level.dimension().identifier().toString();
        for (Zone zone : zones) {
            if (!zone.dimension.equals(dimension)
                    || !zone.village.isWithinBorder(pos, WarConfig.instance.protectionMargin)
                    || WarManager.fightsAgainst(player.getUUID(), zone.key)) continue;
            String relation = relation(zone, player);
            boolean forbidden = relation.equals("enemy") || relation.equals("neutral")
                    && (action == Action.INTERACT || !WarConfig.instance.neutralCanBuild);
            if (forbidden) {
                long now = System.currentTimeMillis();
                if (now - LAST_MESSAGE.getOrDefault(player.getUUID(), 0L) > 2000 && player instanceof ServerPlayer server) {
                    LAST_MESSAGE.put(player.getUUID(), now);
                    EasyKingdoms.say(server, "territory_denied");
                }
                return false;
            }
        }
        return true;
    }

    private static InteractionResult result(boolean allowed) {
        return allowed ? InteractionResult.PASS : InteractionResult.FAIL;
    }

    /** Monsters stay fair game, and players are not affected. */
    private static boolean protectedEntity(Entity entity) {
        return !(entity instanceof Enemy) && !(entity instanceof Player);
    }

    static void register() {
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) ->
                allowed(level, player, pos, Action.BREAK));
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            // Sneaking with a block in hand only places it, everything else uses the block
            boolean placing = player.isShiftKeyDown() && player.getItemInHand(hand).getItem() instanceof BlockItem;
            return result(allowed(level, player, hit.getBlockPos(), placing ? Action.BUILD : Action.INTERACT));
        });
        UseItemCallback.EVENT.register((player, level, hand) ->
                result(!(player.getItemInHand(hand).getItem() instanceof BucketItem)
                        || allowed(level, player, player.blockPosition(), Action.BUILD)));
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                result(!protectedEntity(entity)
                        || allowed(level, player, entity.blockPosition(), Action.INTERACT)));
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                result(!protectedEntity(entity)
                        || allowed(level, player, entity.blockPosition(), Action.INTERACT)));
    }
}
