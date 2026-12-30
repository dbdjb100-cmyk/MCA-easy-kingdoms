package io.github.dbdjb100cmyk.easykingdoms;

import com.google.gson.Gson;
import com.mojang.serialization.Codec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** Saves the WarBook with the world, as JSON text. Call setDirty() after every change. */
public class Wars extends SavedData {
    private static final Codec<Wars> CODEC = Codec.STRING.xmap(
            json -> new Wars(new Gson().fromJson(json, WarBook.class)),
            data -> new Gson().toJson(data.book));

    private static final SavedDataType<Wars> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("mcaeasykingdoms", "wars"), Wars::new, CODEC, null);

    public final WarBook book;

    private Wars() {
        this(new WarBook());
    }

    private Wars(WarBook book) {
        this.book = book;
    }

    public static Wars get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }
}
