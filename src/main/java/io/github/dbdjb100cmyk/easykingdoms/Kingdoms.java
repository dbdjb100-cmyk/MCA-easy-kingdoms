package io.github.dbdjb100cmyk.easykingdoms;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.List;

/** Saves the kingdoms with the world. Call setDirty() after every change. */
public class Kingdoms extends SavedData {
    private static final Codec<KingdomBook.Kingdom> KINGDOM = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("founder").forGetter((KingdomBook.Kingdom k) -> k.founder),
            Codec.STRING.fieldOf("name").forGetter((KingdomBook.Kingdom k) -> k.name),
            Codec.STRING.optionalFieldOf("capital", "").forGetter((KingdomBook.Kingdom k) -> k.capital),
            Codec.unboundedMap(Codec.STRING, Codec.STRING).fieldOf("members").forGetter((KingdomBook.Kingdom k) -> k.members)
    ).apply(i, KingdomBook.Kingdom::new));

    private static final Codec<Kingdoms> CODEC = KINGDOM.listOf()
            .xmap(Kingdoms::new, data -> List.copyOf(data.book.all()));

    private static final SavedDataType<Kingdoms> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("mcaeasykingdoms", "kingdoms"), Kingdoms::new, CODEC, null);

    public final KingdomBook book;

    private Kingdoms() {
        this(List.of());
    }

    private Kingdoms(List<KingdomBook.Kingdom> saved) {
        this.book = new KingdomBook(saved);
    }

    public static Kingdoms get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }
}
