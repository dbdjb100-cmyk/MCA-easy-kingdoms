package io.github.dbdjb100cmyk.easykingdoms;

import com.google.gson.Gson;
import com.mojang.serialization.Codec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.HashMap;
import java.util.Map;

/** Saves who is held by the slave trader or works for a player. Call setDirty() after every change. */
public class Captives extends SavedData {
    public static final class Captive {
        public String owner = ""; // "" while the trader still has them
        public String trader = "";
        public long remainingMillis; // how long the trader still stays
    }

    public static final class Book {
        public final Map<String, Captive> captives = new HashMap<>(); // villager uuid -> captive
    }

    private static final Codec<Captives> CODEC = Codec.STRING.xmap(
            json -> new Captives(new Gson().fromJson(json, Book.class)),
            data -> new Gson().toJson(data.book));

    private static final SavedDataType<Captives> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("mcaeasykingdoms", "captives"), Captives::new, CODEC, null);

    public final Book book;

    private Captives() {
        this(new Book());
    }

    private Captives(Book book) {
        this.book = book;
    }

    public static Captives get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }
}
