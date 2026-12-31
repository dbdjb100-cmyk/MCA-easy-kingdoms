package io.github.dbdjb100cmyk.easykingdoms;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.conczin.mca.Config;
import net.conczin.mca.entity.VillagerEntityMCA;
import net.conczin.mca.entity.ai.relationship.AgeState;
import net.conczin.mca.entity.ai.relationship.Gender;
import net.conczin.mca.registry.ProfessionsMCA;
import net.conczin.mca.resources.Names;
import net.conczin.mca.server.world.data.Village;
import net.conczin.mca.server.world.data.VillageManager;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.npc.wanderingtrader.WanderingTrader;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The slave trader turns up now and then with a shackled adult villager, who can be set
 * free or bought as a worker. A captive can never be married or have children.
 */
public final class SlaveTrade {
    private static final String MARK = "\u26d3 "; // chain sign in front of the name
    private static MinecraftServer activeServer;

    static void register() {
        // Both hands are stopped, but only the main hand gets an answer
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                !level.isClientSide() && player instanceof ServerPlayer visitor
                        && offer(visitor, entity, hand == InteractionHand.MAIN_HAND)
                        ? InteractionResult.SUCCESS : InteractionResult.PASS);
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> died(entity));
    }

    private static Captives.Captive find(Entity villager) {
        if (activeServer == null) return null;
        return Captives.get(activeServer).book.captives.get(villager.getUUID().toString());
    }

    // ----- asked by the mixins -----

    /** Still with the trader, or working for a player: no marriage, no children. */
    public static boolean isUnfree(Entity villager) {
        return find(villager) != null;
    }

    /** Only the one who bought a worker may give orders. */
    public static boolean mayCommand(ServerPlayer player, Entity villager) {
        Captives.Captive captive = find(villager);
        return captive == null || captive.owner.equals(player.getUUID().toString());
    }

    // ----- right click -----

    /** Returns true if the click was about the slave trade and nothing else should happen. */
    private static boolean offer(ServerPlayer player, Entity entity, boolean answer) {
        MinecraftServer server = player.level().getServer();
        String id = entity.getUUID().toString();
        Map<String, Captives.Captive> captives = Captives.get(server).book.captives;

        if (captives.values().stream().anyMatch(c -> c.owner.isEmpty() && c.trader.equals(id))) {
            if (answer) EasyKingdoms.say(player, "trader_talk");
            return true;
        }
        Captives.Captive captive = captives.get(id);
        if (captive == null) return false;

        String me = player.getUUID().toString();
        if (captive.owner.isEmpty()) {
            if (!answer) return true;
            WarConfig config = WarConfig.instance;
            player.sendSystemMessage(text("captive_offer", entity.getName())
                    .append(" ").append(button("button_free", "free " + id, config.captiveFreePrice))
                    .append(" ").append(button("button_buy", "buy " + id, config.captiveBuyPrice)));
            return true;
        }
        // The owner can let a worker go while sneaking, otherwise MCA's own menu opens
        if (captive.owner.equals(me) && player.isShiftKeyDown()) {
            if (answer) player.sendSystemMessage(text("worker_offer", entity.getName())
                    .append(" ").append(button("button_release", "release " + id)));
            return true;
        }
        if (!captive.owner.equals(me)) {
            if (answer) EasyKingdoms.say(player, "not_your_worker");
            return true;
        }
        return false;
    }

    private static MutableComponent text(String key, Object... args) {
        return Component.translatable("message.mcaeasykingdoms." + key, args);
    }

    private static MutableComponent button(String key, String command, Object... args) {
        return Component.literal("[").append(text(key, args)).append("]").withStyle(style -> style
                .withColor(ChatFormatting.GREEN)
                .withClickEvent(new ClickEvent.RunCommand("/kingdom captive " + command)));
    }

    // ----- commands -----

    static void addTo(LiteralArgumentBuilder<CommandSourceStack> root) {
        var captive = Commands.literal("captive");
        for (String action : List.of("free", "buy", "release")) {
            captive.then(Commands.literal(action).then(Commands.argument("id", StringArgumentType.word())
                    .executes(ctx -> act(ctx, action))));
        }
        root.then(captive);
        // For testing: the trader appears next to the player right away
        root.then(Commands.literal("trader").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    spawn(player.level(), player.blockPosition().offset(2, 0, 0));
                    return 1;
                }));
    }

    private static int act(CommandContext<CommandSourceStack> ctx, String action) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        String id = StringArgumentType.getString(ctx, "id");
        String me = player.getUUID().toString();
        Captives data = Captives.get(server);
        Captives.Captive captive = data.book.captives.get(id);
        if (captive == null) return EasyKingdoms.say(player, "captive_gone");

        // You have to stand next to them
        if (!(player.level().getEntity(UUID.fromString(id)) instanceof VillagerEntityMCA villager)
                || villager.distanceTo(player) > 8) {
            return EasyKingdoms.say(player, "captive_far");
        }

        if (action.equals("release")) {
            if (!captive.owner.equals(me)) return EasyKingdoms.say(player, "not_your_worker");
            setFree(villager, ProfessionsMCA.ADVENTURER, false);
            villager.getVillagerBrain().getMemoriesForPlayer(player).modHearts(25);
            data.book.captives.remove(id);
            data.setDirty();
            EasyKingdoms.say(player, "released", villager.getName());
            return 1;
        }

        if (!captive.owner.isEmpty()) return EasyKingdoms.say(player, "captive_gone");
        boolean free = action.equals("free");
        int price = free ? WarConfig.instance.captiveFreePrice : WarConfig.instance.captiveBuyPrice;
        if (player.getInventory().countItem(Items.EMERALD) < price) {
            return EasyKingdoms.say(player, "not_enough_emeralds", price);
        }
        ContainerHelper.clearOrCountMatchingItems(player.getInventory(), stack -> stack.is(Items.EMERALD), price, false);
        player.getInventory().setChanged();
        dismissTrader(server, captive.trader);
        unshackle(villager);

        if (free) {
            data.book.captives.remove(id);
            villager.setProfession(BuiltInRegistries.VILLAGER_PROFESSION.getOrThrow(VillagerProfession.NONE).value());
            villager.getVillagerBrain().getMemoriesForPlayer(player).modHearts(50);
            EasyKingdoms.say(player, "freed", villager.getName());
        } else {
            captive.owner = me;
            captive.trader = "";
            // Like a hired mercenary, but for good
            villager.makeMercenary();
            EasyKingdoms.say(player, "bought", villager.getName());
        }
        data.setDirty();
        return 1;
    }

    private static void unshackle(VillagerEntityMCA villager) {
        villager.setCustomName(Component.literal(villager.getName().getString().replace(MARK, "")));
    }

    private static void setFree(VillagerEntityMCA villager, VillagerProfession profession, boolean shackled) {
        if (shackled) unshackle(villager);
        villager.setProfession(profession);
        // An adventurer moves on after a while unless somebody befriends them
        villager.setDespawnDelay(Config.getInstance().adventurerStayTime);
    }

    private static void dismissTrader(MinecraftServer server, String trader) {
        for (ServerLevel level : server.getAllLevels()) {
            Entity entity = level.getEntity(UUID.fromString(trader));
            if (entity != null) entity.discard();
        }
    }

    // ----- deaths -----

    private static void died(Entity entity) {
        if (activeServer == null) return;
        Captives data = Captives.get(activeServer);
        String id = entity.getUUID().toString();
        if (data.book.captives.remove(id) != null) data.setDirty();

        // Without the trader the captive is free
        for (var e : Map.copyOf(data.book.captives).entrySet()) {
            if (!e.getValue().owner.isEmpty() || !e.getValue().trader.equals(id)) continue;
            for (ServerLevel level : activeServer.getAllLevels()) {
                if (level.getEntity(UUID.fromString(e.getKey())) instanceof VillagerEntityMCA villager) {
                    setFree(villager, ProfessionsMCA.ADVENTURER, true);
                }
            }
            data.book.captives.remove(e.getKey());
            data.setDirty();
        }
    }

    // ----- once a second -----

    static void tick(MinecraftServer server) {
        activeServer = server;
        Captives data = Captives.get(server);

        for (var e : Map.copyOf(data.book.captives).entrySet()) {
            Captives.Captive captive = e.getValue();
            if (!captive.owner.isEmpty()) continue;
            captive.remainingMillis -= 1000;
            data.setDirty();
            for (ServerLevel level : server.getAllLevels()) {
                Entity villager = level.getEntity(UUID.fromString(e.getKey()));
                if (villager == null) continue;
                Entity trader = level.getEntity(UUID.fromString(captive.trader));

                if (captive.remainingMillis <= 0) {
                    // The trader moves on and takes the captive along
                    villager.discard();
                    if (trader != null) trader.discard();
                    data.book.captives.remove(e.getKey());
                } else if (trader != null && villager.distanceTo(trader) > 4) {
                    villager.teleportTo(trader.getX() + 1, trader.getY(), trader.getZ());
                }
            }
        }

        // Once a minute: does a trader turn up?
        if (server.getTickCount() % 1200 != 0 || !WarConfig.instance.slaveTrader) return;
        if (data.book.captives.values().stream().anyMatch(c -> c.owner.isEmpty() && c.remainingMillis > 0)) return;
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) return;
        ServerPlayer player = players.get(server.overworld().getRandom().nextInt(players.size()));
        if (server.overworld().getRandom().nextFloat() >= WarConfig.instance.slaveTraderChancePerMinute) return;

        Optional<Village> village = VillageManager.get(player.level()).findNearestVillage(player);
        if (village.isEmpty()) return;
        BlockPos center = BlockPos.ZERO.offset(village.get().getCenter());
        if (!player.level().isLoaded(center)) return;
        int y = player.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX(), center.getZ());
        BlockPos spot = new BlockPos(center.getX(), y, center.getZ());
        if (spawn(player.level(), spot)) {
            for (ServerPlayer other : players) EasyKingdoms.say(other, "trader_arrived", village.get().getName());
        }
    }

    private static boolean spawn(ServerLevel level, BlockPos pos) {
        WanderingTrader trader = EntityTypes.WANDERING_TRADER.spawn(level, pos, EntitySpawnReason.EVENT);
        if (trader == null) return false;
        Gender gender = Gender.getRandom();
        VillagerEntityMCA villager = gender.getVillagerType().spawn(level, pos, EntitySpawnReason.EVENT);
        if (villager == null) {
            trader.discard();
            return false;
        }
        villager.setAge(0); // captives are always adults
        if (villager.getAgeState() != AgeState.ADULT) {
            villager.discard();
            trader.discard();
            return false;
        }
        villager.setCustomName(Component.literal(MARK + Names.pickCitizenName(gender)));
        villager.setDespawnDelay(0); // we decide when they leave
        trader.setDespawnDelay(0);
        trader.setCustomName(text("trader_name"));
        trader.setCustomNameVisible(true);
        trader.setPersistenceRequired();

        Captives data = Captives.get(level.getServer());
        Captives.Captive captive = new Captives.Captive();
        captive.trader = trader.getUUID().toString();
        captive.remainingMillis = WarConfig.instance.slaveTraderStayMinutes * 60_000L;
        data.book.captives.put(villager.getUUID().toString(), captive);
        data.setDirty();
        return true;
    }
}
