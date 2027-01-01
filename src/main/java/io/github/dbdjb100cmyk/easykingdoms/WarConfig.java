package io.github.dbdjb100cmyk.easykingdoms;

import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Settings from config/mcaeasykingdoms.json. The file is created on first start. */
public final class WarConfig {
    public int warDurationMinutes = 60;
    public int attackCooldownOnlineMinutes = 90;
    public int defenseCooldownOnlineMinutes = 90;
    public int peaceTreatyMinutes = 1440; // real time
    public int surrenderChoiceMinutes = 10; // online time to decide after a capital fell
    public boolean protectLastSettlement = true;
    public String defaultRelation = "friend"; // for strangers nobody has set: friend, neutral or enemy
    public boolean neutralCanBuild = true; // neutral players can place (while sneaking) and break
    public int protectionMargin = 16; // blocks around the village border
    public boolean multipleSpouses = true; // where the player is Monarch
    public boolean kingdomTeleport = true;
    public boolean slaveTrader = true;
    public float slaveTraderChancePerMinute = 0.01f;
    public int slaveTraderStayMinutes = 20;
    public int captiveFreePrice = 15; // emeralds
    public int captiveBuyPrice = 25;
    public float flagBaseHealth = 200;
    public float flagHealthPerVillager = 20;

    public static WarConfig instance = new WarConfig();

    static void load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("mcaeasykingdoms.json");
        try {
            if (Files.exists(file)) {
                WarConfig read = new GsonBuilder().create().fromJson(Files.readString(file), WarConfig.class);
                if (read != null) instance = read;
            }
            // Written back, so that new settings appear in old files too
            Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(instance));
        } catch (IOException | com.google.gson.JsonParseException e) {
            System.err.println("[MCA Easy Kingdoms] Could not read " + file + ", using defaults: " + e);
        }
    }
}
