package io.github.dbdjb100cmyk.easykingdoms;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.HashMap;
import java.util.Map;

/** Saves with the world who owns which settlement. */
public class Settlements extends SavedData {
    public record Entry(String owner, String ownerName, String villageName, boolean warConquered) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("owner").forGetter(Entry::owner),
                Codec.STRING.fieldOf("ownerName").forGetter(Entry::ownerName),
                Codec.STRING.fieldOf("villageName").forGetter(Entry::villageName),
                Codec.BOOL.optionalFieldOf("warConquered", false).forGetter(Entry::warConquered)
        ).apply(i, Entry::new));
    }

    private static final Codec<Settlements> CODEC = Codec.unboundedMap(Codec.STRING, Entry.CODEC)
            .xmap(Settlements::new, s -> s.entries);

    private static final SavedDataType<Settlements> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("mcaeasykingdoms", "settlements"), Settlements::new, CODEC, null);

    private final Map<String, Entry> entries;

    private Settlements() {
        this.entries = new HashMap<>();
    }

    private Settlements(Map<String, Entry> entries) {
        this.entries = new HashMap<>(entries);
    }

    public static Settlements get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public Entry find(String key) {
        return entries.get(key);
    }

    public Map<String, Entry> entries() {
        return java.util.Collections.unmodifiableMap(entries);
    }

    public void put(String key, Entry entry) {
        entries.put(key, entry);
        setDirty();
    }
}
