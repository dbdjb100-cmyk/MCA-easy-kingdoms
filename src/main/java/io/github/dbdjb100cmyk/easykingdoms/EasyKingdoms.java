package io.github.dbdjb100cmyk.easykingdoms;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.conczin.mca.resources.Tasks;
import net.conczin.mca.server.world.data.Village;
import net.conczin.mca.server.world.data.VillageManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.world.InteractionResult;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

public class EasyKingdoms implements ModInitializer {
    private static final String KEY = "message.mcaeasykingdoms.";

    @Override
    public void onInitialize() {
        WarConfig.load();
        Protection.register();
        SlaveTrade.register();
        // Nobody may take the banner off a war flag
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                !level.isClientSide() && WarManager.isFlag(entity) ? InteractionResult.FAIL : InteractionResult.PASS);
        // Dealing with one of several spouses
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (player instanceof ServerPlayer visitor) Spouses.visit(visitor, entity);
            return InteractionResult.PASS;
        });
        // The only message we send to the client: the contents of the kingdom screen
        PayloadTypeRegistry.clientboundPlay().register(StatePayload.TYPE, StatePayload.CODEC);
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                {
            var root = Commands.literal("kingdom")
                        .then(Commands.literal("claim").executes(EasyKingdoms::claim))
                        .then(Commands.literal("info").executes(EasyKingdoms::info))
                        .then(Commands.literal("list").executes(EasyKingdoms::list));
            KingdomCommands.addTo(root);
            WarManager.addTo(root);
            SlaveTrade.addTo(root);
            dispatcher.register(root);
        });
        // Every 5 seconds: has somebody earned a capital, or lost it?
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 20 == 0) {
                Protection.tick(server);
                WarManager.tick(server);
                SlaveTrade.tick(server);
            }
            if (server.getTickCount() % 100 == 0) KingdomCommands.updateCapitals(server);
        });
    }

    /** The village whose border the player is standing in. */
    static Optional<Village> villageOf(ServerPlayer player) {
        return VillageManager.get(player.level()).findNearestVillage(player);
    }

    static String keyOf(ServerPlayer player, Village village) {
        return player.level().dimension().identifier() + "#" + village.getId();
    }

    private static int claim(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Optional<Village> found = villageOf(player);
        if (found.isEmpty()) return say(player, "no_village");

        Village village = found.get();
        Settlements data = Settlements.get(ctx.getSource().getServer());
        String key = keyOf(player, village);
        Settlements.Entry entry = data.find(key);

        if (Wars.get(ctx.getSource().getServer()).book.busy(key)) return say(player, "already_at_war");

        if (entry != null && Wars.get(ctx.getSource().getServer()).book.surrenderOf(entry.owner()) != null) {
            return say(player, "surrender_open");
        }

        String me = player.getUUID().toString();
        ServerPlayer owner = null;
        if (entry != null) {
            owner = ctx.getSource().getServer().getPlayerList().getPlayer(java.util.UUID.fromString(entry.owner()));
        }

        ClaimRules.Result result = ClaimRules.check(
                entry == null,
                entry != null && entry.owner().equals(me),
                entry != null && entry.warConquered(),
                owner != null,
                entry != null && Kingdoms.get(ctx.getSource().getServer()).book.sameKingdom(me, entry.owner()),
                Tasks.getRank(village, player).ordinal(),
                village.getReputation(player),
                owner == null ? 0 : Tasks.getRank(village, owner).ordinal(),
                owner == null ? 0 : village.getReputation(owner));

        switch (result) {
            case ALREADY_YOURS -> say(player, "already_yours");
            case RANK_TOO_LOW -> say(player, "rank_too_low");
            case SAME_KINGDOM -> say(player, "same_kingdom");
            case WAR_CONQUERED -> say(player, "war_conquered");
            case OWNER_OFFLINE -> say(player, "owner_offline");
            case OWNER_TOO_HIGH -> say(player, "owner_too_high");
            case OWNER_STRONGER -> say(player, "owner_stronger");
            case OK -> {
                data.put(key, new Settlements.Entry(me, player.getName().getString(), village.getName(), false));
                say(player, "claimed", village.getName());
                if (owner != null) say(owner, "taken", player.getName().getString(), village.getName());
                KingdomCommands.updateCapitals(ctx.getSource().getServer());
            }
        }
        return result == ClaimRules.Result.OK ? 1 : 0;
    }

    private static int info(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Optional<Village> found = villageOf(player);
        if (found.isEmpty()) return say(player, "no_village");

        Village village = found.get();
        Settlements.Entry entry = Settlements.get(ctx.getSource().getServer()).find(keyOf(player, village));
        say(player, "info", village.getName(),
                entry == null ? Component.translatable(KEY + "nobody") : entry.ownerName(),
                Component.translatable(Tasks.getRank(village, player).getTranslationKey()),
                village.getReputation(player));
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        String me = player.getUUID().toString();
        KingdomBook.Kingdom kingdom = Kingdoms.get(ctx.getSource().getServer()).book.of(me);
        if (kingdom != null) say(player, "kingdom", kingdom.name, String.join(", ", kingdom.members.values()));

        int count = 0;
        for (var e : Settlements.get(ctx.getSource().getServer()).entries().entrySet()) {
            Settlements.Entry entry = e.getValue();
            if (entry.owner().equals(me) || kingdom != null && kingdom.members.containsKey(entry.owner())) {
                boolean capital = kingdom != null && kingdom.capital.equals(e.getKey());
                say(player, capital ? "list_capital" : "list_entry", entry.villageName(), entry.ownerName());
                count++;
            }
        }
        if (count == 0) say(player, "list_empty");
        return count;
    }

    /** Sends a translated message; the texts are in assets/mcaeasykingdoms/lang. */
    static int say(ServerPlayer player, String key, Object... args) {
        player.sendSystemMessage(Component.translatable(KEY + key, args));
        return 0;
    }
}
