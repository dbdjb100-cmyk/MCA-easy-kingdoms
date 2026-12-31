package io.github.dbdjb100cmyk.easykingdoms;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.conczin.mca.entity.VillagerEntityMCA;
import net.conczin.mca.resources.Rank;
import net.conczin.mca.resources.Tasks;
import net.conczin.mca.server.world.data.Village;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Everything that happens during a war. */
public final class WarManager {
    /**
     * Who fights on which side right now: a war or a rebellion. Side A is the attacker or the
     * rebel. Rebuilt every second, only for fights that are not paused.
     */
    private record Front(Object fight, Set<String> townsA, Set<String> townsB,
                         Set<String> flagsA, Set<String> flagsB, Set<UUID> sideA, Set<UUID> sideB) {}

    private static List<Front> fronts = List.of();
    private static MinecraftServer activeServer;
    private static long lastTick;

    // ----- questions asked by the mixins -----

    /** Should this guard attack that entity, because of a war or because it is an enemy of the realm? */
    public static boolean isWarEnemy(Entity guard, Entity target) {
        if (!(guard instanceof VillagerEntityMCA villager) || !villager.isGuard()) return false;
        if (fronts.isEmpty() && !(target instanceof ServerPlayer)) return false;
        String home = homeKey(villager);
        if (target instanceof ServerPlayer player && Protection.isHostileVisitor(home, player)) return true;
        for (Front f : fronts) {
            boolean sideA = f.townsA.contains(home);
            if (!sideA && !f.townsB.contains(home)) continue;
            Set<String> enemyTowns = sideA ? f.townsB : f.townsA;
            Set<String> enemyFlags = sideA ? f.flagsB : f.flagsA;
            Set<UUID> enemies = sideA ? f.sideB : f.sideA;

            if (target instanceof ServerPlayer player) return enemies.contains(player.getUUID());
            if (target instanceof VillagerEntityMCA other) return other.isGuard() && enemyTowns.contains(homeKey(other));
            return target instanceof ArmorStand && enemyFlags.contains(target.getUUID().toString());
        }
        return false;
    }

    /** True if the player is on the other side of a running fight of this settlement. */
    static boolean fightsAgainst(UUID player, String settlement) {
        return fronts.stream().anyMatch(f -> f.townsB.contains(settlement) && f.sideA.contains(player)
                || f.townsA.contains(settlement) && f.sideB.contains(player));
    }

    /** Returns null if the armor stand is not a war flag, otherwise whether the hit counted. */
    public static Boolean hitFlag(ArmorStand stand, DamageSource source, float damage) {
        if (activeServer == null || !isFlag(stand)) return null;
        String id = stand.getUUID().toString();
        Wars wars = Wars.get(activeServer);
        Entity by = source.getEntity();

        for (Front f : fronts) {
            boolean flagOfA = f.flagsA.contains(id);
            if (by == null || !flagOfA && !f.flagsB.contains(id)) continue;
            boolean enemy;
            if (by instanceof ServerPlayer player) {
                enemy = (flagOfA ? f.sideB : f.sideA).contains(player.getUUID());
            } else {
                enemy = by instanceof VillagerEntityMCA guard && guard.isGuard()
                        && (flagOfA ? f.townsB : f.townsA).contains(homeKey(guard));
            }
            if (!enemy) return false;
            float hit = Math.min(damage, 20); // no one-hit kills
            if (f.fight instanceof WarBook.War war) {
                if (flagOfA) war.sourceHp = Math.max(0, war.sourceHp - hit);
                else war.targetHp = Math.max(0, war.targetHp - hit);
            } else {
                WarBook.Flag flag = wars.book.rebellionFlag(id);
                if (flag != null) flag.hp = Math.max(0, flag.hp - hit);
            }
            wars.setDirty();
            return true;
        }
        return false; // paused: the flag cannot be damaged
    }

    public static boolean isFlag(Entity entity) {
        if (activeServer == null) return false;
        String id = entity.getUUID().toString();
        WarBook book = Wars.get(activeServer).book;
        return book.wars.stream().anyMatch(w -> w.sourceFlag.equals(id) || w.targetFlag.equals(id))
                || book.rebellionFlag(id) != null;
    }

    private static String homeKey(VillagerEntityMCA villager) {
        return villager.getResidency().getHomeVillage()
                .map(v -> villager.level().dimension().identifier() + "#" + v.getId())
                .orElse("");
    }

    // ----- once a second -----

    static void tick(MinecraftServer server) {
        activeServer = server;
        long now = System.currentTimeMillis();
        long passed = Math.min(Math.max(now - lastTick, 0), 2000); // ignores time the game was not running
        lastTick = now;

        Wars wars = Wars.get(server);
        WarBook book = wars.book;
        Settlements settlements = Settlements.get(server);
        KingdomBook kingdoms = Kingdoms.get(server).book;
        List<Front> active = new java.util.ArrayList<>();

        removeOldFlags(server, wars);
        tickSurrenders(server, wars, passed);

        for (WarBook.War war : List.copyOf(book.wars)) {
            Settlements.Entry source = settlements.find(war.source);
            Settlements.Entry target = settlements.find(war.target);
            if (source == null || target != null && kingdoms.sameKingdom(source.owner(), target.owner())) {
                end(server, wars, war);
                continue;
            }

            // Nobody can lose a settlement while offline
            boolean paused = !online(server, source.owner()) || target != null && !online(server, target.owner());
            if (!paused) war.elapsedMillis += passed;
            wars.setDirty();

            placeOrUpdateFlag(server, wars, war, true);
            placeOrUpdateFlag(server, wars, war, false);

            if (war.targetHp <= 0) conquer(server, wars, war, true);
            else if (war.sourceHp <= 0) conquer(server, wars, war, false);
            else if (war.elapsedMillis >= WarConfig.instance.warDurationMinutes * 60_000L) {
                announce(server, war, "war_draw", war.sourceName, war.targetName);
                startCooldowns(server, war);
                end(server, wars, war);
            } else if (!paused) {
                Set<UUID> attackers = side(kingdoms, war.attacker);
                attackers.addAll(side(kingdoms, source.owner()));
                Set<UUID> defenders = target == null ? new HashSet<>() : side(kingdoms, target.owner());
                active.add(new Front(war, Set.of(war.source), Set.of(war.target),
                        Set.of(war.sourceFlag), Set.of(war.targetFlag), attackers, defenders));
            }
        }
        tickRebellions(server, wars, passed, active);
        fronts = active;

        for (WarBook.Cooldown cooldown : List.copyOf(book.cooldowns)) {
            Settlements.Entry entry = settlements.find(cooldown.settlement);
            if (entry == null) continue;
            long goal = 60_000L * (cooldown.attack
                    ? WarConfig.instance.attackCooldownOnlineMinutes
                    : WarConfig.instance.defenseCooldownOnlineMinutes);
            Set<UUID> people = new HashSet<>(Set.of(UUID.fromString(entry.owner())));
            KingdomBook.Kingdom k = kingdoms.of(entry.owner());
            if (k != null) k.rulers.forEach(r -> people.add(UUID.fromString(r)));
            for (UUID id : people) {
                if (book.cooldowns.contains(cooldown) && server.getPlayerList().getPlayer(id) != null) {
                    book.countOnline(cooldown, id.toString(), passed, goal);
                    wars.setDirty();
                }
            }
        }
    }

    private static boolean online(MinecraftServer server, String player) {
        return server.getPlayerList().getPlayer(UUID.fromString(player)) != null;
    }

    /** The player and everybody in the same kingdom. */
    private static Set<UUID> side(KingdomBook kingdoms, String player) {
        Set<UUID> side = new HashSet<>();
        side.add(UUID.fromString(player));
        KingdomBook.Kingdom k = kingdoms.of(player);
        if (k != null) k.members.keySet().forEach(m -> side.add(UUID.fromString(m)));
        return side;
    }

    private static ServerLevel levelOf(MinecraftServer server, String key) {
        String dimension = key.substring(0, key.lastIndexOf('#'));
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().identifier().toString().equals(dimension)) return level;
        }
        return null;
    }

    private static void placeOrUpdateFlag(MinecraftServer server, Wars wars, WarBook.War war, boolean isSource) {
        String id = isSource ? war.sourceFlag : war.targetFlag;
        String placed = flag(server, isSource ? war.source : war.target, id,
                isSource ? war.sourceName : war.targetName, isSource ? war.sourceHp : war.targetHp,
                isSource ? war.sourceMax : war.targetMax, isSource ? DyeColor.RED : DyeColor.BLUE);
        if (placed.equals(id)) return;
        if (isSource) war.sourceFlag = placed;
        else war.targetFlag = placed;
        wars.setDirty();
    }

    /**
     * A flag is an armor stand wearing a banner. It appears as soon as its area is loaded.
     * Returns the id of the flag, "" if it could not be placed yet.
     */
    private static String flag(MinecraftServer server, String key, String id, String town,
                               float hp, float max, DyeColor color) {
        ServerLevel level = levelOf(server, key);
        if (level == null) return id;
        Component name = Component.literal("⚑ " + town + " " + (int) Math.ceil(hp) + "/" + (int) max);

        if (!id.isEmpty()) {
            Entity stand = level.getEntity(UUID.fromString(id));
            if (stand != null) stand.setCustomName(name);
            return id;
        }

        Optional<Village> village = KingdomCommands.villageByKey(server, key);
        if (village.isEmpty()) return id;
        BlockPos center = BlockPos.ZERO.offset(village.get().getCenter());
        if (!level.isLoaded(center)) return id;
        // Next to the bell if there is one, otherwise in the middle of the village
        BlockPos spot = level.getPoiManager()
                .findClosest(type -> type.is(PoiTypes.MEETING), center, 96, PoiManager.Occupancy.ANY)
                .map(bell -> bell.offset(2, 0, 0))
                .orElse(center);
        if (!level.isLoaded(spot)) return id;
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spot.getX(), spot.getZ());

        ArmorStand stand = EntityTypes.ARMOR_STAND.create(level, EntitySpawnReason.EVENT);
        if (stand == null) return id;
        stand.snapTo(spot.getX() + 0.5, y, spot.getZ() + 0.5);
        stand.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.BANNER.pick(color)));
        stand.setNoGravity(true);
        stand.setGlowingTag(true);
        stand.setCustomName(name);
        stand.setCustomNameVisible(true);
        level.addFreshEntity(stand);
        return stand.getUUID().toString();
    }

    private static void removeOldFlags(MinecraftServer server, Wars wars) {
        for (String id : List.copyOf(wars.book.oldFlags)) {
            for (ServerLevel level : server.getAllLevels()) {
                Entity stand = level.getEntity(UUID.fromString(id));
                if (stand != null) {
                    stand.discard();
                    wars.book.oldFlags.remove(id);
                    wars.setDirty();
                    break;
                }
            }
        }
    }

    private static void end(MinecraftServer server, Wars wars, WarBook.War war) {
        wars.book.wars.remove(war);
        if (!war.sourceFlag.isEmpty()) wars.book.oldFlags.add(war.sourceFlag);
        if (!war.targetFlag.isEmpty()) wars.book.oldFlags.add(war.targetFlag);
        fronts = fronts.stream().filter(f -> f.fight != war).toList();
        wars.setDirty();
        removeOldFlags(server, wars);
    }

    private static void startCooldowns(MinecraftServer server, WarBook.War war) {
        WarBook book = Wars.get(server).book;
        book.addCooldown(war.source, true);
        // An unowned village has nobody whose online time could end the waiting
        if (Settlements.get(server).find(war.target) != null) book.addCooldown(war.target, false);
    }

    /** One flag fell. targetFell: the attacker wins the attacked village, otherwise the other way round. */
    private static void conquer(MinecraftServer server, Wars wars, WarBook.War war, boolean targetFell) {
        Settlements settlements = Settlements.get(server);
        Settlements.Entry source = settlements.find(war.source);
        Settlements.Entry target = settlements.find(war.target);
        announce(server, war, targetFell ? "war_won" : "war_repelled", war.sourceName, war.targetName);

        // Who loses what? Has to be checked before the owner changes
        KingdomBook kingdoms = Kingdoms.get(server).book;
        String lostKey = targetFell ? war.target : war.source;
        Settlements.Entry lost = targetFell ? target : source;
        KingdomBook.Kingdom loser = lost == null ? null : kingdoms.of(lost.owner());
        boolean capitalFell = loser != null && loser.capital.equals(lostKey) && (targetFell || target != null);

        if (targetFell) {
            settlements.put(war.target, new Settlements.Entry(war.attacker, war.attackerName, war.targetName, true));
        } else if (target != null) {
            settlements.put(war.source, new Settlements.Entry(target.owner(), target.ownerName(), source.villageName(), true));
        }
        startCooldowns(server, war);
        end(server, wars, war);
        if (capitalFell) {
            String winner = targetFell ? war.attacker : target.owner();
            String winnerName = targetFell ? war.attackerName : target.ownerName();
            capitalFallen(server, wars, loser, winner, winnerName);
        }
        KingdomCommands.updateCapitals(server);
    }

    // ----- after a capital fell -----

    /** The settlements a player owns, by key. A copy, so owners can be changed while going through it. */
    static Map<String, Settlements.Entry> ownedBy(MinecraftServer server, String player) {
        Map<String, Settlements.Entry> owned = new LinkedHashMap<>();
        Settlements.get(server).entries().forEach((key, entry) -> {
            if (entry.owner().equals(player)) owned.put(key, entry);
        });
        return owned;
    }

    /** The beaten kingdom falls apart; every member with settlements gets an open surrender. */
    private static void capitalFallen(MinecraftServer server, Wars wars, KingdomBook.Kingdom loser,
                                      String winner, String winnerName) {
        Kingdoms kingdoms = Kingdoms.get(server);
        Map<String, String> members = new LinkedHashMap<>(loser.members);
        Set<String> rulers = new HashSet<>(loser.rulers);
        members.keySet().forEach(kingdoms.book::remove);
        kingdoms.setDirty();

        members.forEach((id, name) -> {
            tell(server, id, "capital_fallen", winnerName);
            Map<String, Settlements.Entry> owned = ownedBy(server, id);
            // Their other wars are over
            for (String key : owned.keySet()) {
                WarBook.War other = wars.book.warOf(key);
                if (other != null) end(server, wars, other);
            }
            if (owned.isEmpty() || id.equals(winner)) return;

            WarBook.Surrender s = new WarBook.Surrender();
            s.loser = id;
            s.loserName = name;
            s.winner = winner;
            s.winnerName = winnerName;
            s.awaitingWinner = !rulers.contains(id);
            wars.book.surrenders.add(s);
            if (s.awaitingWinner) tell(server, winner, "decide_member", name);
            else askToKeep(server, wars, s);
        });
        wars.setDirty();
    }

    /** With a single settlement there is nothing to choose. */
    private static void askToKeep(MinecraftServer server, Wars wars, WarBook.Surrender s) {
        Map<String, Settlements.Entry> owned = ownedBy(server, s.loser);
        if (owned.size() > 1) tell(server, s.loser, "choose_keep");
        else keep(server, wars, s, owned.keySet().stream().findFirst().orElse(null));
    }

    /** The loser keeps this one settlement, the winner gets the rest. */
    private static void keep(MinecraftServer server, Wars wars, WarBook.Surrender s, String kept) {
        Settlements settlements = Settlements.get(server);
        ownedBy(server, s.loser).forEach((key, entry) -> {
            if (key.equals(kept)) {
                wars.book.lastKept.put(key, s.loser);
                tell(server, s.loser, "kept", entry.villageName());
            } else {
                settlements.put(key, new Settlements.Entry(s.winner, s.winnerName, entry.villageName(), true));
            }
        });
        wars.book.surrenders.remove(s);
        wars.setDirty();
        KingdomCommands.updateCapitals(server);
    }

    /** The winner lets a simple member join with everything, or not. */
    private static void judge(MinecraftServer server, Wars wars, WarBook.Surrender s, boolean allow) {
        if (allow) {
            Kingdoms kingdoms = Kingdoms.get(server);
            KingdomBook.Kingdom k = kingdoms.book.getOrFound(s.winner, s.winnerName);
            kingdoms.book.join(k, s.loser, s.loserName, false);
            kingdoms.setDirty();
            wars.book.surrenders.remove(s);
            wars.setDirty();
            tell(server, s.loser, "allowed", s.winnerName);
            tell(server, s.winner, "joined", s.loserName, k.name);
        } else {
            s.awaitingWinner = false;
            s.waitedMillis = 0;
            wars.setDirty();
            askToKeep(server, wars, s);
        }
    }

    private static void tickSurrenders(MinecraftServer server, Wars wars, long passed) {
        for (WarBook.Surrender s : List.copyOf(wars.book.surrenders)) {
            if (!online(server, s.awaitingWinner ? s.winner : s.loser)) continue;
            s.waitedMillis += passed;
            wars.setDirty();
            if (s.waitedMillis < WarConfig.instance.surrenderChoiceMinutes * 60_000L) continue;

            // Too slow: a member is not let in; a loser keeps the most populated settlement
            if (s.awaitingWinner) {
                judge(server, wars, s, false);
            } else {
                String biggest = ownedBy(server, s.loser).keySet().stream()
                        .max(Comparator.comparingInt((String key) -> KingdomCommands.villageByKey(server, key)
                                .map(Village::getPopulation).orElse(0)))
                        .orElse(null);
                keep(server, wars, s, biggest);
            }
        }
        // The protection ends for good once the player has something else
        boolean changed = wars.book.lastKept.entrySet().removeIf(e -> {
            Map<String, Settlements.Entry> owned = ownedBy(server, e.getValue());
            return owned.size() != 1 || !owned.containsKey(e.getKey());
        });
        if (changed) wars.setDirty();
    }

    private static void tell(MinecraftServer server, String player, String key, Object... args) {
        ServerPlayer online = server.getPlayerList().getPlayer(UUID.fromString(player));
        if (online != null) EasyKingdoms.say(online, key, args);
    }

    private static int choose(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        String key = StringArgumentType.getString(ctx, "key");
        Wars wars = Wars.get(server);
        WarBook.Surrender s = wars.book.surrenderOf(player.getUUID().toString());
        if (s == null || s.awaitingWinner || !ownedBy(server, s.loser).containsKey(key)) {
            return EasyKingdoms.say(player, "nothing_to_decide");
        }
        keep(server, wars, s, key);
        return 1;
    }

    private static int decide(CommandContext<CommandSourceStack> ctx, boolean allow) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        String name = StringArgumentType.getString(ctx, "name");
        String me = player.getUUID().toString();
        Wars wars = Wars.get(server);
        for (WarBook.Surrender s : wars.book.surrenders) {
            if (s.awaitingWinner && s.winner.equals(me) && s.loserName.equalsIgnoreCase(name)) {
                judge(server, wars, s, allow);
                return 1;
            }
        }
        return EasyKingdoms.say(player, "nothing_to_decide");
    }

    private static void announce(MinecraftServer server, WarBook.War war, String key, Object... args) {
        Settlements settlements = Settlements.get(server);
        KingdomBook kingdoms = Kingdoms.get(server).book;
        Set<UUID> people = side(kingdoms, war.attacker);
        for (String town : new String[]{war.source, war.target}) {
            Settlements.Entry e = settlements.find(town);
            if (e != null) people.addAll(side(kingdoms, e.owner()));
        }
        for (UUID id : people) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) EasyKingdoms.say(player, key, args);
        }
    }

    // ----- rebellions -----

    /** The rebel lord and whoever holds the capital. */
    static boolean inRebellion(MinecraftServer server, String player) {
        for (WarBook.Rebellion r : Wars.get(server).book.rebellions) {
            Settlements.Entry capital = Settlements.get(server).find(r.capital.key);
            if (r.rebel.equals(player) || capital != null && capital.owner().equals(player)) return true;
        }
        return false;
    }

    private static void tickRebellions(MinecraftServer server, Wars wars, long passed, List<Front> active) {
        Settlements settlements = Settlements.get(server);
        KingdomBook kingdoms = Kingdoms.get(server).book;

        for (WarBook.Rebellion r : List.copyOf(wars.book.rebellions)) {
            Settlements.Entry capital = settlements.find(r.capital.key);
            if (capital == null || capital.owner().equals(r.rebel)) {
                finish(server, wars, r, WarBook.Ending.TRUCE);
                continue;
            }
            // Nobody can lose a settlement while offline
            boolean paused = !online(server, r.rebel) || !online(server, capital.owner());
            if (!paused) r.elapsedMillis += passed;
            wars.setDirty();

            Set<String> towns = new HashSet<>();
            Set<String> flags = new HashSet<>();
            for (WarBook.Flag town : r.towns) {
                if (town.fallen()) {
                    if (!town.entity.isEmpty()) {
                        wars.book.oldFlags.add(town.entity);
                        town.entity = "";
                        announceRebellion(server, r, "rebel_town_fallen", town.name);
                    }
                    continue;
                }
                town.entity = flag(server, town.key, town.entity, town.name, town.hp, town.max, DyeColor.RED);
                towns.add(town.key);
                flags.add(town.entity);
            }
            WarBook.Flag flag = r.capital;
            flag.entity = flag(server, flag.key, flag.entity, flag.name, flag.hp, flag.max, DyeColor.BLUE);

            WarBook.Ending ending = WarBook.endingOf(r, WarConfig.instance.warDurationMinutes * 60_000L);
            if (ending != null) {
                finish(server, wars, r, ending);
            } else if (!paused) {
                active.add(new Front(r, towns, Set.of(flag.key), flags, Set.of(flag.entity),
                        new HashSet<>(Set.of(UUID.fromString(r.rebel))), side(kingdoms, capital.owner())));
            }
        }
    }

    /** The ruler with the settlement closest to the lost one; the lord of the capital if none is near. */
    private static Map.Entry<String, String> nearestRuler(MinecraftServer server, KingdomBook.Kingdom k,
                                                          String lost, Settlements.Entry capital) {
        String dimension = lost.substring(0, lost.lastIndexOf('#') + 1);
        Optional<Village> village = KingdomCommands.villageByKey(server, lost);
        String best = capital.owner();
        double distance = Double.MAX_VALUE;
        if (k != null && village.isPresent()) {
            for (var e : Settlements.get(server).entries().entrySet()) {
                if (!k.rulers.contains(e.getValue().owner()) || !e.getKey().startsWith(dimension)) continue;
                Optional<Village> other = KingdomCommands.villageByKey(server, e.getKey());
                if (other.isEmpty()) continue;
                double d = village.get().getCenter().distSqr(other.get().getCenter());
                if (d < distance) {
                    distance = d;
                    best = e.getValue().owner();
                }
            }
        }
        String name = k == null || !k.members.containsKey(best) ? capital.ownerName() : k.members.get(best);
        return Map.entry(best, name);
    }

    /** Lost settlements go to the closest ruler, the standing ones stay with the lord. */
    private static void finish(MinecraftServer server, Wars wars, WarBook.Rebellion r, WarBook.Ending ending) {
        Settlements settlements = Settlements.get(server);
        Kingdoms kingdoms = Kingdoms.get(server);
        Settlements.Entry capital = settlements.find(r.capital.key);
        KingdomBook.Kingdom realm = capital == null ? null : kingdoms.book.of(capital.owner());

        announceRebellion(server, r, "rebellion_" + ending.name().toLowerCase(java.util.Locale.ROOT), r.rebelName);
        wars.book.rebellions.remove(r);
        fronts = fronts.stream().filter(f -> f.fight != r).toList();
        if (!r.capital.entity.isEmpty()) wars.book.oldFlags.add(r.capital.entity);

        long now = System.currentTimeMillis();
        for (WarBook.Flag town : r.towns) {
            if (!town.entity.isEmpty()) wars.book.oldFlags.add(town.entity);
            Settlements.Entry entry = settlements.find(town.key);
            if (entry == null || !entry.owner().equals(r.rebel)) continue;
            if (town.fallen() && capital != null) {
                var ruler = nearestRuler(server, realm, town.key, capital);
                settlements.put(town.key, new Settlements.Entry(ruler.getKey(), ruler.getValue(), entry.villageName(), true));
            } else if (ending == WarBook.Ending.PEACE) {
                wars.book.addTreaty(town.key, r.capital.key, now + WarConfig.instance.peaceTreatyMinutes * 60_000L);
            } else if (ending == WarBook.Ending.TIMEOUT) {
                wars.book.addCooldown(town.key, true);
            }
        }
        if (ending == WarBook.Ending.TIMEOUT) wars.book.addCooldown(r.capital.key, false);

        if (!ending.independent() && realm != null
                && kingdoms.book.join(realm, r.rebel, r.rebelName, false)) {
            realm.bound.add(r.rebel);
            if (r.wasCommander) realm.commanders.add(r.rebel);
            if (r.wasDiplomat) realm.diplomats.add(r.rebel);
        }
        kingdoms.setDirty();

        if (ending == WarBook.Ending.VICTORY && capital != null) {
            settlements.put(r.capital.key,
                    new Settlements.Entry(r.rebel, r.rebelName, capital.villageName(), true));
            if (realm != null) capitalFallen(server, wars, realm, r.rebel, r.rebelName);
        }
        wars.setDirty();
        removeOldFlags(server, wars);
        KingdomCommands.updateCapitals(server);
    }

    private static void announceRebellion(MinecraftServer server, WarBook.Rebellion r, String key, Object... args) {
        Set<UUID> people = new HashSet<>(Set.of(UUID.fromString(r.rebel)));
        Settlements.Entry capital = Settlements.get(server).find(r.capital.key);
        if (capital != null) people.addAll(side(Kingdoms.get(server).book, capital.owner()));
        for (UUID id : people) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) EasyKingdoms.say(player, key, args);
        }
    }

    private static WarBook.Flag newFlag(String key, Village village, String name) {
        WarBook.Flag flag = new WarBook.Flag();
        flag.key = key;
        flag.name = name;
        flag.max = flag.hp = WarConfig.instance.flagBaseHealth
                + WarConfig.instance.flagHealthPerVillager * village.getPopulation();
        return flag;
    }

    private static int rebel(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        String me = player.getUUID().toString();
        Kingdoms kingdoms = Kingdoms.get(server);
        Settlements settlements = Settlements.get(server);
        Wars wars = Wars.get(server);

        if (!kingdoms.book.isBound(me)) return EasyKingdoms.say(player, "no_need_to_rebel");
        KingdomBook.Kingdom k = kingdoms.book.of(me);
        Map<String, Settlements.Entry> owned = ownedBy(server, me);
        if (owned.isEmpty()) return EasyKingdoms.say(player, "no_province");
        Settlements.Entry capital = k.capital.isEmpty() ? null : settlements.find(k.capital);
        if (capital == null) return EasyKingdoms.say(player, "no_capital");
        if (capital.owner().equals(me)) return EasyKingdoms.say(player, "capital_is_yours");
        if (!online(server, capital.owner())) return EasyKingdoms.say(player, "owner_offline");
        if (wars.book.surrenderOf(me) != null || wars.book.surrenderOf(capital.owner()) != null) {
            return EasyKingdoms.say(player, "surrender_open");
        }
        Optional<Village> seat = KingdomCommands.villageByKey(server, k.capital);
        if (seat.isEmpty() || wars.book.busy(k.capital)) return EasyKingdoms.say(player, "already_at_war");

        WarBook.Rebellion r = new WarBook.Rebellion();
        r.rebel = me;
        r.rebelName = player.getName().getString();
        r.capital = newFlag(k.capital, seat.get(), capital.villageName());
        for (var e : owned.entrySet()) {
            Optional<Village> village = KingdomCommands.villageByKey(server, e.getKey());
            if (village.isEmpty() || wars.book.busy(e.getKey())) return EasyKingdoms.say(player, "already_at_war");
            if (wars.book.onCooldown(e.getKey(), true)) return EasyKingdoms.say(player, "attack_cooldown");
            if (wars.book.atPeace(e.getKey(), k.capital, System.currentTimeMillis())) {
                return EasyKingdoms.say(player, "at_peace");
            }
            r.towns.add(newFlag(e.getKey(), village.get(), e.getValue().villageName()));
        }

        r.wasCommander = k.commanders.contains(me);
        r.wasDiplomat = k.diplomats.contains(me);
        // The province is on its own while it fights
        kingdoms.book.remove(me);
        kingdoms.setDirty();
        wars.book.rebellions.add(r);
        wars.setDirty();
        announceRebellion(server, r, "rebellion_started", r.rebelName);
        return 1;
    }

    private static int negotiateRebellion(ServerPlayer player, MinecraftServer server, String key, String kind) {
        Wars wars = Wars.get(server);
        WarBook.Rebellion r = wars.book.rebellionOf(key);
        if (r == null) return EasyKingdoms.say(player, "no_war");
        String me = player.getUUID().toString();
        KingdomBook kingdoms = Kingdoms.get(server).book;
        Settlements.Entry capital = Settlements.get(server).find(r.capital.key);

        boolean rebelSide = r.rebel.equals(me);
        boolean realmSide = capital != null && (capital.owner().equals(me) || kingdoms.sameKingdom(me, capital.owner()));
        boolean allowed = rebelSide || realmSide
                && (kind.equals("peace") ? kingdoms.canOfferPeace(me) : kingdoms.canOfferTruce(me));
        if (!allowed) return EasyKingdoms.say(player, "need_diplomat");

        if (r.offer.equals(kind) && r.offerFromRebel != rebelSide) {
            finish(server, wars, r, kind.equals("peace") ? WarBook.Ending.PEACE : WarBook.Ending.TRUCE);
        } else {
            r.offer = kind;
            r.offerFromRebel = rebelSide;
            wars.setDirty();
            announceRebellion(server, r, "offer_" + kind, player.getName().getString());
        }
        return 1;
    }

    // ----- commands -----

    static void addTo(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(Commands.literal("rebel").executes(KingdomCommands.refreshing(WarManager::rebel)))
                .then(Commands.literal("keep").then(Commands.argument("key", StringArgumentType.greedyString())
                        .executes(KingdomCommands.refreshing(WarManager::choose))))
                .then(Commands.literal("allow").then(Commands.argument("name", StringArgumentType.word())
                        .executes(KingdomCommands.refreshing(ctx -> decide(ctx, true)))))
                .then(Commands.literal("deny").then(Commands.argument("name", StringArgumentType.word())
                        .executes(KingdomCommands.refreshing(ctx -> decide(ctx, false)))))
                .then(Commands.literal("war").then(Commands.argument("from", StringArgumentType.greedyString())
                        .executes(KingdomCommands.refreshing(WarManager::declare))))
                .then(Commands.literal("peace").then(Commands.argument("target", StringArgumentType.greedyString())
                        .executes(KingdomCommands.refreshing(ctx -> negotiate(ctx, "peace")))))
                .then(Commands.literal("truce").then(Commands.argument("target", StringArgumentType.greedyString())
                        .executes(KingdomCommands.refreshing(ctx -> negotiate(ctx, "truce")))));
    }

    /** Stand in the village you attack; "from" is the key of your own settlement. */
    private static int declare(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        String from = StringArgumentType.getString(ctx, "from");
        String me = player.getUUID().toString();

        Optional<Village> here = EasyKingdoms.villageOf(player);
        if (here.isEmpty()) return EasyKingdoms.say(player, "no_village");
        String targetKey = EasyKingdoms.keyOf(player, here.get());

        KingdomBook kingdoms = Kingdoms.get(server).book;
        Settlements settlements = Settlements.get(server);
        Settlements.Entry source = settlements.find(from);
        Settlements.Entry target = settlements.find(targetKey);
        Wars wars = Wars.get(server);

        if (!kingdoms.canStartWar(me)) return EasyKingdoms.say(player, "need_commander");
        if (source == null || !(source.owner().equals(me) || kingdoms.sameKingdom(me, source.owner()))) {
            return EasyKingdoms.say(player, "not_in_kingdom");
        }
        if (from.equals(targetKey) || target != null
                && (target.owner().equals(me) || kingdoms.sameKingdom(me, target.owner()))) {
            return EasyKingdoms.say(player, "war_own");
        }
        Optional<Village> base = KingdomCommands.villageByKey(server, from);
        if (base.isEmpty() || !Tasks.getRank(base.get(), player).isAtLeast(Rank.NOBLE)) {
            return EasyKingdoms.say(player, "war_need_noble");
        }
        if (!online(server, source.owner()) || target != null && !online(server, target.owner())) {
            return EasyKingdoms.say(player, "owner_offline");
        }
        if (wars.book.busy(from) || wars.book.busy(targetKey)) {
            return EasyKingdoms.say(player, "already_at_war");
        }
        if (wars.book.surrenderOf(source.owner()) != null
                || target != null && wars.book.surrenderOf(target.owner()) != null) {
            return EasyKingdoms.say(player, "surrender_open");
        }
        if (target != null && WarConfig.instance.protectLastSettlement
                && wars.book.isProtected(targetKey, target.owner(), ownedBy(server, target.owner()).size())) {
            return EasyKingdoms.say(player, "protected");
        }
        if (wars.book.onCooldown(from, true)) return EasyKingdoms.say(player, "attack_cooldown");
        if (wars.book.onCooldown(targetKey, false)) return EasyKingdoms.say(player, "defense_cooldown");
        if (wars.book.atPeace(from, targetKey, System.currentTimeMillis())) return EasyKingdoms.say(player, "at_peace");

        WarBook.War war = new WarBook.War();
        war.source = from;
        war.target = targetKey;
        war.sourceName = source.villageName();
        war.targetName = here.get().getName();
        war.attacker = me;
        war.attackerName = player.getName().getString();
        WarConfig config = WarConfig.instance;
        war.sourceMax = war.sourceHp = config.flagBaseHealth + config.flagHealthPerVillager * base.get().getPopulation();
        war.targetMax = war.targetHp = config.flagBaseHealth + config.flagHealthPerVillager * here.get().getPopulation();
        wars.book.wars.add(war);
        wars.setDirty();
        announce(server, war, "war_started", war.attackerName, war.sourceName, war.targetName);
        return 1;
    }

    /** One side offers peace or truce, a ruler of the other side accepts with the same command. */
    private static int negotiate(CommandContext<CommandSourceStack> ctx, String kind) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        String targetKey = StringArgumentType.getString(ctx, "target");
        String me = player.getUUID().toString();

        Wars wars = Wars.get(server);
        WarBook.War war = wars.book.warOf(targetKey);
        if (war == null) return negotiateRebellion(player, server, targetKey, kind);
        KingdomBook kingdoms = Kingdoms.get(server).book;
        Settlements.Entry source = Settlements.get(server).find(war.source);
        Settlements.Entry target = Settlements.get(server).find(war.target);

        boolean attackerSide = source != null && (source.owner().equals(me) || kingdoms.sameKingdom(me, source.owner()));
        boolean defenderSide = target != null && (target.owner().equals(me) || kingdoms.sameKingdom(me, target.owner()));
        boolean allowed = kind.equals("peace") ? kingdoms.canOfferPeace(me) : kingdoms.canOfferTruce(me);
        if (!(attackerSide || defenderSide) || !allowed) return EasyKingdoms.say(player, "need_diplomat");

        if (war.offer.equals(kind) && war.offerFromAttacker != attackerSide) {
            if (kind.equals("peace")) {
                wars.book.addTreaty(war.source, war.target,
                        System.currentTimeMillis() + WarConfig.instance.peaceTreatyMinutes * 60_000L);
            }
            announce(server, war, "war_ended_" + kind, war.sourceName, war.targetName);
            end(server, wars, war);
        } else {
            war.offer = kind;
            war.offerFromAttacker = attackerSide;
            wars.setDirty();
            announce(server, war, "offer_" + kind, player.getName().getString());
        }
        return 1;
    }
}
