package io.github.dbdjb100cmyk.easykingdoms;

import com.google.gson.Gson;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.conczin.mca.resources.Rank;
import net.conczin.mca.resources.Tasks;
import net.conczin.mca.server.world.data.Village;
import net.conczin.mca.server.world.data.VillageManager;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Kingdom commands: capital, members, titles. */
final class KingdomCommands {
    private record Invite(String inviter, boolean asRuler) {}

    /** Open invitations by invited player. Forgotten when the server stops. */
    private static final Map<String, Invite> INVITES = new HashMap<>();

    static void addTo(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.executes(ctx -> {
                    sendState(ctx.getSource().getPlayerOrException(), true);
                    return 1;
                })
                .then(Commands.literal("open").executes(ctx -> {
                    sendState(ctx.getSource().getPlayerOrException(), true);
                    return 1;
                }))
                .then(Commands.literal("capital")
                        .executes(refreshing(ctx -> setCapital(ctx, null)))
                        .then(Commands.argument("key", StringArgumentType.greedyString())
                                .executes(refreshing(ctx -> setCapital(ctx, StringArgumentType.getString(ctx, "key"))))))
                .then(Commands.literal("invite").then(Commands.argument("player", EntityArgument.player())
                        .executes(refreshing(ctx -> invite(ctx, false)))))
                .then(Commands.literal("invitecoruler").then(Commands.argument("player", EntityArgument.player())
                        .executes(refreshing(ctx -> invite(ctx, true)))))
                .then(Commands.literal("accept").executes(refreshing(KingdomCommands::accept)))
                .then(Commands.literal("kick").then(Commands.argument("name", StringArgumentType.word())
                        .executes(refreshing(KingdomCommands::kick))))
                .then(Commands.literal("commander").then(Commands.argument("name", StringArgumentType.word())
                        .executes(refreshing(ctx -> toggleTitle(ctx, true)))))
                .then(Commands.literal("diplomat").then(Commands.argument("name", StringArgumentType.word())
                        .executes(refreshing(ctx -> toggleTitle(ctx, false)))))
                .then(Commands.literal("relation")
                        .then(Commands.argument("province", StringArgumentType.word())
                                .then(Commands.argument("status", StringArgumentType.word())
                                        .then(Commands.argument("player", EntityArgument.player())
                                                .executes(refreshing(KingdomCommands::relation))))))
                .then(Commands.literal("secession").then(Commands.argument("name", StringArgumentType.word())
                        .executes(refreshing(KingdomCommands::secession))))
                .then(Commands.literal("tp").then(Commands.argument("key", StringArgumentType.greedyString())
                        .executes(KingdomCommands::teleport)))
                .then(Commands.literal("leave").executes(refreshing(KingdomCommands::leave)))
                .then(Commands.literal("name").then(Commands.argument("text", StringArgumentType.greedyString())
                        .executes(refreshing(KingdomCommands::rename))));
    }

    /** Runs the command, then updates the kingdom screen if the player has it open. */
    static Command<CommandSourceStack> refreshing(Command<CommandSourceStack> command) {
        return ctx -> {
            int result = command.run(ctx);
            sendState(ctx.getSource().getPlayerOrException(), false);
            return result;
        };
    }

    /** Collects everything the screen shows and sends it to that player. */
    private static void sendState(ServerPlayer player, boolean open) {
        MinecraftServer server = player.level().getServer();
        Kingdoms kingdoms = Kingdoms.get(server);
        String me = player.getUUID().toString();
        KingdomBook.Kingdom k = kingdoms.book.of(me);

        KingdomView view = new KingdomView();
        view.open = open;
        view.me = player.getName().getString();
        view.name = k == null ? "" : k.name;
        view.ruler = kingdoms.book.isRuler(me);
        view.shared = k != null && k.members.size() > 1;

        Invite invite = INVITES.get(me);
        KingdomBook.Kingdom inviting = invite == null ? null : kingdoms.book.of(invite.inviter());
        if (inviting != null) {
            view.invitedTo = inviting.name;
            view.invitedAsRuler = invite.asRuler();
        }

        if (k != null) {
            for (var m : k.members.entrySet()) {
                KingdomView.Member member = new KingdomView.Member();
                member.name = m.getValue();
                member.ruler = k.rulers.contains(m.getKey());
                member.commander = k.commanders.contains(m.getKey());
                member.diplomat = k.diplomats.contains(m.getKey());
                view.members.add(member);
            }
        }

        for (var e : Settlements.get(server).entries().entrySet()) {
            String owner = e.getValue().owner();
            if (!owner.equals(me) && (k == null || !k.members.containsKey(owner))) continue;
            KingdomView.Town town = new KingdomView.Town();
            town.key = e.getKey();
            town.name = e.getValue().villageName();
            town.owner = e.getValue().ownerName();
            town.capital = k != null && k.capital.equals(e.getKey());
            town.population = villageByKey(server, e.getKey()).map(Village::getPopulation).orElse(0);
            view.towns.add(town);
        }

        for (ServerPlayer other : server.getPlayerList().getPlayers()) {
            String id = other.getUUID().toString();
            if (id.equals(me) || k != null && k.rulers.contains(id)) continue;
            KingdomView.Candidate candidate = new KingdomView.Candidate();
            candidate.name = other.getName().getString();
            candidate.member = k != null && k.members.containsKey(id);
            view.candidates.add(candidate);
        }

        // Diplomacy tab: the provinces this player may change
        view.canPeace = kingdoms.book.canOfferPeace(me);
        view.canTruce = kingdoms.book.canOfferTruce(me);
        Map<String, String> provinces = new java.util.LinkedHashMap<>(); // name -> member uuid
        if (kingdoms.book.canSetRelation(me, "")) provinces.put("kingdom", "");
        if (k != null) {
            for (var m : k.members.entrySet()) {
                if (!k.rulers.contains(m.getKey()) && kingdoms.book.canSetRelation(me, m.getKey())) {
                    provinces.put(m.getValue(), m.getKey());
                }
            }
        }
        for (var province : provinces.entrySet()) {
            KingdomView.Province shown = new KingdomView.Province();
            shown.name = province.getKey();
            if (k != null && !province.getValue().isEmpty()) {
                shown.bound = k.bound.contains(province.getValue());
                shown.canSetSecession = kingdoms.book.canSetSecession(me, province.getValue());
            }
            for (ServerPlayer other : server.getPlayerList().getPlayers()) {
                String id = other.getUUID().toString();
                if (id.equals(me) || k != null && k.members.containsKey(id)) continue;
                KingdomView.Relation relation = new KingdomView.Relation();
                relation.name = other.getName().getString();
                relation.status = k == null ? "default"
                        : k.relations.getOrDefault(province.getValue() + "|" + id, "default");
                shown.relations.add(relation);
            }
            view.provinces.add(shown);
        }

        // War tab
        view.mustRebel = kingdoms.book.isBound(me) && !WarManager.ownedBy(server, me).isEmpty();
        for (WarBook.Rebellion r : Wars.get(server).book.rebellions) {
            Settlements.Entry capital = Settlements.get(server).find(r.capital.key);
            boolean realm = capital != null && kingdoms.book.sameKingdom(me, capital.owner());
            if (!r.rebel.equals(me) && !realm) continue;
            KingdomView.RebellionInfo info = new KingdomView.RebellionInfo();
            info.target = r.capital.key;
            info.rebelName = r.rebelName;
            info.capitalName = r.capital.name;
            info.capitalHp = (int) Math.ceil(r.capital.hp);
            info.minutesLeft = (int) Math.ceil(
                    (WarConfig.instance.warDurationMinutes * 60_000L - r.elapsedMillis) / 60_000.0);
            info.offer = r.offer;
            for (WarBook.Flag town : r.towns) {
                KingdomView.FlagInfo flag = new KingdomView.FlagInfo();
                flag.name = town.name;
                flag.hp = (int) Math.ceil(town.hp);
                info.towns.add(flag);
            }
            view.rebellions.add(info);
        }
        for (WarBook.Surrender s : Wars.get(server).book.surrenders) {
            if (s.awaitingWinner && s.winner.equals(me)) view.decisions.add(s.loserName);
            if (s.loser.equals(me)) {
                if (s.awaitingWinner) view.waitingForWinner = true;
                else view.mustKeep = true;
            }
        }
        view.canWar = kingdoms.book.canStartWar(me);
        Optional<Village> here = EasyKingdoms.villageOf(player);
        if (here.isPresent()) {
            Settlements.Entry entry = Settlements.get(server).find(EasyKingdoms.keyOf(player, here.get()));
            if (entry == null || !entry.owner().equals(me) && !kingdoms.book.sameKingdom(me, entry.owner())) {
                view.targetName = here.get().getName();
            }
        }
        for (WarBook.War war : Wars.get(server).book.wars) {
            boolean mine = view.towns.stream().anyMatch(t -> t.key.equals(war.source) || t.key.equals(war.target));
            if (!mine) continue;
            KingdomView.WarInfo info = new KingdomView.WarInfo();
            info.target = war.target;
            info.sourceName = war.sourceName;
            info.targetName = war.targetName;
            info.sourceHp = (int) Math.ceil(war.sourceHp);
            info.targetHp = (int) Math.ceil(war.targetHp);
            info.minutesLeft = (int) Math.ceil(
                    (WarConfig.instance.warDurationMinutes * 60_000L - war.elapsedMillis) / 60_000.0);
            info.offer = war.offer;
            view.wars.add(info);
        }

        ServerPlayNetworking.send(player, new StatePayload(new Gson().toJson(view)));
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

    /** Without a key it means the village the player stands in. */
    private static int setCapital(CommandContext<CommandSourceStack> ctx, String key) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        if (key == null) {
            Optional<Village> here = EasyKingdoms.villageOf(player);
            if (here.isEmpty()) return EasyKingdoms.say(player, "no_village");
            key = EasyKingdoms.keyOf(player, here.get());
        }

        String me = player.getUUID().toString();
        Kingdoms kingdoms = Kingdoms.get(server);
        Settlements.Entry entry = Settlements.get(server).find(key);
        if (entry == null || !(entry.owner().equals(me) || kingdoms.book.sameKingdom(me, entry.owner()))) {
            return EasyKingdoms.say(player, "not_in_kingdom");
        }
        Optional<Village> village = villageByKey(server, key);
        if (village.isEmpty() || Tasks.getRank(village.get(), player) != Rank.MONARCH) {
            return EasyKingdoms.say(player, "need_monarch");
        }
        if (!kingdoms.book.isRuler(me)) return EasyKingdoms.say(player, "ruler_only");

        KingdomBook.Kingdom k = kingdoms.book.getOrFound(me, player.getName().getString());
        boolean atWar = Settlements.get(server).entries().entrySet().stream().anyMatch(e ->
                k.members.containsKey(e.getValue().owner()) && Wars.get(server).book.busy(e.getKey()));
        if (atWar) return EasyKingdoms.say(player, "capital_war");
        k.capital = key;
        kingdoms.setDirty();
        tell(server, k, "capital_set", village.get().getName());
        return 1;
    }

    private static int invite(CommandContext<CommandSourceStack> ctx, boolean asRuler) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
        Kingdoms kingdoms = Kingdoms.get(ctx.getSource().getServer());
        String me = player.getUUID().toString();
        String other = target.getUUID().toString();
        if (me.equals(other)) return EasyKingdoms.say(player, "invite_self");
        if (!kingdoms.book.isRuler(me)) return EasyKingdoms.say(player, "ruler_only");

        KingdomBook.Kingdom k = kingdoms.book.getOrFound(me, player.getName().getString());
        kingdoms.setDirty();
        // A simple member can still be invited to become co-ruler
        if (k.rulers.contains(other) || k.members.containsKey(other) && !asRuler) {
            return EasyKingdoms.say(player, "already_member");
        }

        INVITES.put(other, new Invite(me, asRuler));
        EasyKingdoms.say(target, asRuler ? "invited_ruler" : "invited", player.getName().getString(), k.name);
        EasyKingdoms.say(player, "invite_sent", target.getName().getString());
        sendState(target, false);
        return 1;
    }

    private static int accept(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        Kingdoms kingdoms = Kingdoms.get(server);
        String me = player.getUUID().toString();

        Invite invite = INVITES.get(me);
        KingdomBook.Kingdom k = invite == null ? null : kingdoms.book.of(invite.inviter());
        // The inviter must still be a ruler
        if (k == null || !k.rulers.contains(invite.inviter())) return EasyKingdoms.say(player, "no_invite");
        if (WarManager.inRebellion(server, me) || WarManager.inRebellion(server, invite.inviter())
                && Wars.get(server).book.rebellions.stream().anyMatch(r -> r.rebel.equals(invite.inviter()))) {
            return EasyKingdoms.say(player, "in_rebellion");
        }
        if (!kingdoms.book.join(k, me, player.getName().getString(), invite.asRuler())) {
            return EasyKingdoms.say(player, "leave_first");
        }

        INVITES.remove(me);
        kingdoms.setDirty();
        tell(server, k, invite.asRuler() ? "joined_ruler" : "joined", player.getName().getString(), k.name);
        return 1;
    }

    /** The uuid of the member with that name, or null. */
    private static String memberByName(KingdomBook.Kingdom k, String name) {
        for (var member : k.members.entrySet()) {
            if (member.getValue().equalsIgnoreCase(name)) return member.getKey();
        }
        return null;
    }

    private static int kick(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        Kingdoms kingdoms = Kingdoms.get(server);
        String me = player.getUUID().toString();
        String name = StringArgumentType.getString(ctx, "name");

        KingdomBook.Kingdom k = kingdoms.book.of(me);
        if (k == null || !k.rulers.contains(me)) return EasyKingdoms.say(player, "ruler_only");
        String target = memberByName(k, name);
        if (target == null) return EasyKingdoms.say(player, "no_such_member");
        if (k.rulers.contains(target)) return EasyKingdoms.say(player, "cannot_kick_ruler");

        if (WarManager.inRebellion(server, target)) return EasyKingdoms.say(player, "in_rebellion");

        tell(server, k, "kicked", k.members.get(target));
        kingdoms.book.remove(target);
        kingdoms.setDirty();
        return 1;
    }

    private static int toggleTitle(CommandContext<CommandSourceStack> ctx, boolean commander) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        Kingdoms kingdoms = Kingdoms.get(server);
        String me = player.getUUID().toString();

        KingdomBook.Kingdom k = kingdoms.book.of(me);
        if (k == null || !k.rulers.contains(me)) return EasyKingdoms.say(player, "ruler_only");
        String target = memberByName(k, StringArgumentType.getString(ctx, "name"));
        if (target == null || k.rulers.contains(target)) return EasyKingdoms.say(player, "no_such_member");

        var titles = commander ? k.commanders : k.diplomats;
        boolean granted = !titles.remove(target);
        if (granted) titles.add(target);
        kingdoms.setDirty();
        tell(server, k, (commander ? "commander_" : "diplomat_") + (granted ? "on" : "off"), k.members.get(target));
        return 1;
    }

    /** province is "kingdom" or the name of a member; status "default" removes the setting. */
    private static int relation(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
        Kingdoms kingdoms = Kingdoms.get(ctx.getSource().getServer());
        String me = player.getUUID().toString();
        String other = target.getUUID().toString();
        String status = StringArgumentType.getString(ctx, "status");
        if (!java.util.Set.of("friend", "neutral", "enemy", "default").contains(status)) {
            return EasyKingdoms.say(player, "bad_status");
        }

        KingdomBook.Kingdom k = kingdoms.book.getOrFound(me, player.getName().getString());
        kingdoms.setDirty();
        if (k.members.containsKey(other)) return EasyKingdoms.say(player, "relation_member");

        String name = StringArgumentType.getString(ctx, "province");
        String province = name.equalsIgnoreCase("kingdom") ? "" : memberByName(k, name);
        if (province == null || k.rulers.contains(province)) return EasyKingdoms.say(player, "no_such_member");
        if (!kingdoms.book.canSetRelation(me, province)) return EasyKingdoms.say(player, "need_diplomat");

        if (status.equals("default")) k.relations.remove(province + "|" + other);
        else k.relations.put(province + "|" + other, status);
        EasyKingdoms.say(player, "relation_set_" + status, target.getName().getString());
        return 1;
    }

    /** Switches whether a member's province may leave freely or only by rebelling. */
    private static int secession(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        Kingdoms kingdoms = Kingdoms.get(server);
        String me = player.getUUID().toString();

        KingdomBook.Kingdom k = kingdoms.book.of(me);
        String member = k == null ? null : memberByName(k, StringArgumentType.getString(ctx, "name"));
        if (member == null || !kingdoms.book.canSetSecession(me, member)) {
            return EasyKingdoms.say(player, "need_diplomat");
        }
        boolean bound = !k.bound.remove(member);
        if (bound) k.bound.add(member);
        kingdoms.setDirty();
        tell(server, k, bound ? "secession_bound" : "secession_free", k.members.get(member));
        return 1;
    }

    /** Every member may travel to every settlement of the kingdom. */
    private static int teleport(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        String me = player.getUUID().toString();
        String key = StringArgumentType.getString(ctx, "key");
        if (!WarConfig.instance.kingdomTeleport) return EasyKingdoms.say(player, "teleport_off");

        Settlements.Entry entry = Settlements.get(server).find(key);
        if (entry == null || !(entry.owner().equals(me) || Kingdoms.get(server).book.sameKingdom(me, entry.owner()))) {
            return EasyKingdoms.say(player, "not_in_kingdom");
        }
        Optional<Village> village = villageByKey(server, key);
        String dimension = key.substring(0, key.lastIndexOf('#'));
        for (ServerLevel level : server.getAllLevels()) {
            if (village.isEmpty() || !level.dimension().identifier().toString().equals(dimension)) continue;
            BlockPos center = BlockPos.ZERO.offset(village.get().getCenter());
            level.getChunk(center.getX() >> 4, center.getZ() >> 4); // loads it, so that the height is known
            // Next to the bell if there is one, otherwise in the middle of the village
            BlockPos spot = level.getPoiManager()
                    .findClosest(type -> type.is(PoiTypes.MEETING), center, 96, PoiManager.Occupancy.ANY)
                    .map(bell -> bell.offset(1, 0, 1))
                    .orElse(center);
            level.getChunk(spot.getX() >> 4, spot.getZ() >> 4);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spot.getX(), spot.getZ());
            player.stopRiding();
            player.teleportTo(level, spot.getX() + 0.5, y, spot.getZ() + 0.5, Set.<Relative>of(),
                    player.getYRot(), player.getXRot(), false);
            EasyKingdoms.say(player, "teleported", entry.villageName());
            return 1;
        }
        return EasyKingdoms.say(player, "no_village");
    }

    private static int leave(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        Kingdoms kingdoms = Kingdoms.get(server);
        String me = player.getUUID().toString();

        KingdomBook.Kingdom k = kingdoms.book.of(me);
        if (k == null || k.members.size() == 1) return EasyKingdoms.say(player, "nothing_to_leave");
        if (WarManager.inRebellion(server, me)) return EasyKingdoms.say(player, "in_rebellion");
        if (kingdoms.book.isBound(me) && !WarManager.ownedBy(server, me).isEmpty()) {
            return EasyKingdoms.say(player, "must_rebel");
        }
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
        if (!kingdoms.book.isRuler(me)) return EasyKingdoms.say(player, "ruler_only");

        KingdomBook.Kingdom k = kingdoms.book.getOrFound(me, player.getName().getString());
        k.name = name;
        kingdoms.setDirty();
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
