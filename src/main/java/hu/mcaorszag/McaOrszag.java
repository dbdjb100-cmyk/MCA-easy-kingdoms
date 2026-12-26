package hu.mcaorszag;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.conczin.mca.resources.Tasks;
import net.conczin.mca.server.world.data.Village;
import net.conczin.mca.server.world.data.VillageManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

public class McaOrszag implements ModInitializer {
    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("orszag")
                        .then(Commands.literal("foglal").executes(McaOrszag::claim))
                        .then(Commands.literal("info").executes(McaOrszag::info))
                        .then(Commands.literal("lista").executes(McaOrszag::list))));
    }

    /** Az a falu, amelynek a határán belül a játékos áll. */
    private static Optional<Village> villageOf(ServerPlayer player) {
        return VillageManager.get(player.level()).findNearestVillage(player);
    }

    private static String keyOf(ServerPlayer player, Village village) {
        return player.level().dimension().identifier() + "#" + village.getId();
    }

    private static int claim(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Optional<Village> found = villageOf(player);
        if (found.isEmpty()) return say(player, "Nem állsz faluban.");

        Village village = found.get();
        Settlements data = Settlements.get(ctx.getSource().getServer());
        String key = keyOf(player, village);
        Settlements.Entry entry = data.find(key);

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
                Tasks.getRank(village, player).ordinal(),
                village.getReputation(player),
                owner == null ? 0 : Tasks.getRank(village, owner).ordinal(),
                owner == null ? 0 : village.getReputation(owner));

        switch (result) {
            case ALREADY_YOURS -> say(player, "Ez a település már a tiéd.");
            case RANK_TOO_LOW -> say(player, "Legalább Merchant rang kell ebben a faluban.");
            case WAR_CONQUERED -> say(player, "Háborúval foglalt települést nem lehet békésen elvenni.");
            case OWNER_OFFLINE -> say(player, "A tulajdonos nincs a szerveren.");
            case OWNER_STRONGER -> say(player, "A tulajdonos rangja magasabb, vagy legalább annyi szíve van, mint neked.");
            case OK -> {
                data.put(key, new Settlements.Entry(me, player.getName().getString(), village.getName(), false));
                say(player, "Mostantól a tiéd: " + village.getName());
                if (owner != null) say(owner, player.getName().getString() + " átvette tőled: " + village.getName());
            }
        }
        return result == ClaimRules.Result.OK ? 1 : 0;
    }

    private static int info(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Optional<Village> found = villageOf(player);
        if (found.isEmpty()) return say(player, "Nem állsz faluban.");

        Village village = found.get();
        Settlements.Entry entry = Settlements.get(ctx.getSource().getServer()).find(keyOf(player, village));
        say(player, village.getName() + " | tulajdonos: " + (entry == null ? "nincs" : entry.ownerName())
                + " | a rangod: " + Tasks.getRank(village, player)
                + " | szíveid: " + village.getReputation(player));
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        String me = player.getUUID().toString();
        int count = 0;
        for (Settlements.Entry entry : Settlements.get(ctx.getSource().getServer()).all()) {
            if (entry.owner().equals(me)) {
                say(player, "- " + entry.villageName());
                count++;
            }
        }
        if (count == 0) say(player, "Még nincs településed.");
        return count;
    }

    private static int say(ServerPlayer player, String text) {
        player.sendSystemMessage(Component.literal(text));
        return 0;
    }
}
