package io.github.dbdjb100cmyk.easykingdoms;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.conczin.mca.resources.Rank;
import net.conczin.mca.resources.Tasks;
import net.conczin.mca.server.world.data.Village;
import net.conczin.mca.server.world.data.VillageManager;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Capital and co-rule commands. */
final class KingdomCommands {
    /** Open invitations (invited player -> inviter). Forgotten when the server stops. */
    private static final Map<String, String> INVITES = new HashMap<>();

    static void addTo(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(Commands.literal("capital").executes(KingdomCommands::setCapital))
                .then(Commands.literal("invite").then(Commands.argument("player", EntityArgument.player())
                        .executes(KingdomCommands::invite)))
                .then(Commands.literal("accept").executes(KingdomCommands::accept))
                .then(Commands.literal("kick").then(Commands.argument("name", StringArgumentType.word())
                        .executes(KingdomCommands::kick)))
                .then(Commands.literal("leave").executes(KingdomCommands::leave))
                .then(Commands.literal("name").then(Commands.argument("text", StringArgumentType.greedyString())
                        .executes(KingdomCommands::rename)));
    }

    /**
     * The first settlement where its owner is Monarch becomes the capital automatically.
     * A capital that no longer belongs to the kingdom is dropped.
     */
    static void updateCapitals(MinecraftServer server) {
        Kingdoms kingdoms = Kingdoms.get(server);
        Settlements settlements = Settlements.get(server);

        for (var e : settlements.entries().entrySet()) {
            String owner = e.getValue().owner();
            KingdomBook.Kingdom k = kingdoms.book.of(owner);
            if (k != null && !k.capital.isEmpty()) continue;

            ServerPlayer player = server.getPlayerList().getPlayer(UUID.fromString(owner));
            if (player == null) continue;
            Optional<Village> village = villageByKey(server, e.getKey());
            if (village.isEmpty() || Tasks.getRank(village.get(), player) != Rank.MONARCH) continue;

            k = kingdoms.book.getOrFound(owner, player.getName().getString());
            k.capital = e.getKey();
            kingdoms.setDirty();
            tell(server, k, "capital_set", village.get().getName());
        }

        for (KingdomBook.Kingdom k : kingdoms.book.all()) {
            if (k.capital.isEmpty()) continue;
            Settlements.Entry capital = settlements.find(k.capital);
            if (capital != null && k.members.containsKey(capital.owner())) continue;
            k.capital = "";
            kingdoms.setDirty();
            tell(server, k, "capital_lost");
        }
    }

    static Optional<Village> villageByKey(MinecraftServer server, String key) {
        int split = key.lastIndexOf('#');
        String dimension = key.substring(0, split);
        int id = Integer.parseInt(key.substring(split + 1));
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().identifier().toString().equals(dimension)) {
                return VillageManager.get(level).getOrEmpty(id);
            }
        }
        return Optional.empty();
    }

    private static int setCapital(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        Optional<Village> village = EasyKingdoms.villageOf(player);
        if (village.isEmpty()) return EasyKingdoms.say(player, "no_village");

        String me = player.getUUID().toString();
        String key = EasyKingdoms.keyOf(player, village.get());
        Kingdoms kingdoms = Kingdoms.get(server);
        Settlements.Entry entry = Settlements.get(server).find(key);
        if (entry == null || !(entry.owner().equals(me) || kingdoms.book.sameKingdom(me, entry.owner()))) {
            return EasyKingdoms.say(player, "not_in_kingdom");
        }
        if (Tasks.getRank(village.get(), player) != Rank.MONARCH) return EasyKingdoms.say(player, "need_monarch");

        KingdomBook.Kingdom k = kingdoms.book.getOrFound(me, player.getName().getString());
        if (!k.founder.equals(me)) return EasyKingdoms.say(player, "founder_only");
        // TODO: refuse while the kingdom is at war
        k.capital = key;
        kingdoms.setDirty();
        tell(server, k, "capital_set", village.get().getName());
        return 1;
    }

    private static int invite(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
        Kingdoms kingdoms = Kingdoms.get(ctx.getSource().getServer());
        String me = player.getUUID().toString();
        String other = target.getUUID().toString();
        if (me.equals(other)) return EasyKingdoms.say(player, "invite_self");

        KingdomBook.Kingdom k = kingdoms.book.getOrFound(me, player.getName().getString());
        kingdoms.setDirty();
        if (!k.founder.equals(me)) return EasyKingdoms.say(player, "founder_only");
        if (k.members.containsKey(other)) return EasyKingdoms.say(player, "already_member");

        INVITES.put(other, me);
        EasyKingdoms.say(target, "invited", player.getName().getString(), k.name);
        EasyKingdoms.say(player, "invite_sent", target.getName().getString());
        return 1;
    }

    private static int accept(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        Kingdoms kingdoms = Kingdoms.get(server);
        String me = player.getUUID().toString();

        String inviter = INVITES.get(me);
        KingdomBook.Kingdom k = inviter == null ? null : kingdoms.book.of(inviter);
        if (k == null) return EasyKingdoms.say(player, "no_invite");
        if (!kingdoms.book.join(k, me, player.getName().getString())) return EasyKingdoms.say(player, "leave_first");

        INVITES.remove(me);
        kingdoms.setDirty();
        tell(server, k, "joined", player.getName().getString(), k.name);
        return 1;
    }

    private static int kick(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        Kingdoms kingdoms = Kingdoms.get(server);
        String me = player.getUUID().toString();
        String name = StringArgumentType.getString(ctx, "name");

        KingdomBook.Kingdom k = kingdoms.book.of(me);
        if (k == null || !k.founder.equals(me)) return EasyKingdoms.say(player, "founder_only");
        for (var member : k.members.entrySet()) {
            if (member.getValue().equalsIgnoreCase(name) && !member.getKey().equals(me)) {
                tell(server, k, "kicked", member.getValue());
                kingdoms.book.remove(member.getKey());
                kingdoms.setDirty();
                return 1;
            }
        }
        return EasyKingdoms.say(player, "no_such_member");
    }

    private static int leave(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        Kingdoms kingdoms = Kingdoms.get(server);
        String me = player.getUUID().toString();

        KingdomBook.Kingdom k = kingdoms.book.of(me);
        if (k == null || k.members.size() == 1) return EasyKingdoms.say(player, "nothing_to_leave");
        tell(server, k, "left", player.getName().getString());
        kingdoms.book.remove(me);
        kingdoms.setDirty();
        return 1;
    }

    private static int rename(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        Kingdoms kingdoms = Kingdoms.get(server);
        String me = player.getUUID().toString();
        String name = StringArgumentType.getString(ctx, "text").strip();
        if (name.isEmpty() || name.length() > 32) return EasyKingdoms.say(player, "bad_name");

        KingdomBook.Kingdom k = kingdoms.book.getOrFound(me, player.getName().getString());
        kingdoms.setDirty();
        if (!k.founder.equals(me)) return EasyKingdoms.say(player, "founder_only");
        k.name = name;
        tell(server, k, "renamed", name);
        return 1;
    }

    /** Message to every online member. */
    private static void tell(MinecraftServer server, KingdomBook.Kingdom k, String key, Object... args) {
        for (String member : k.members.keySet()) {
            ServerPlayer player = server.getPlayerList().getPlayer(UUID.fromString(member));
            if (player != null) EasyKingdoms.say(player, key, args);
        }
    }
}
