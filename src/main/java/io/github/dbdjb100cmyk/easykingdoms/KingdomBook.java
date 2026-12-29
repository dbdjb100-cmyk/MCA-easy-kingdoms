package io.github.dbdjb100cmyk.easykingdoms;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Who belongs to which kingdom. A kingdom is a group of players: the settlements of all
 * members together form the realm. Has no Minecraft code, so it can be tested alone.
 */
public final class KingdomBook {
    public static final class Kingdom {
        public String founder;
        public String name;
        public String capital; // settlement key, "" if none
        public final Map<String, String> members = new LinkedHashMap<>(); // uuid -> player name

        public Kingdom(String founder, String name, String capital, Map<String, String> members) {
            this.founder = founder;
            this.name = name;
            this.capital = capital;
            this.members.putAll(members);
        }
    }

    private final List<Kingdom> kingdoms = new ArrayList<>();

    public KingdomBook(List<Kingdom> saved) {
        kingdoms.addAll(saved);
    }

    public List<Kingdom> all() {
        return kingdoms;
    }

    /** The kingdom of the player, or null. */
    public Kingdom of(String player) {
        for (Kingdom k : kingdoms) {
            if (k.members.containsKey(player)) return k;
        }
        return null;
    }

    public Kingdom getOrFound(String player, String playerName) {
        Kingdom k = of(player);
        if (k == null) {
            k = new Kingdom(player, playerName, "", Map.of(player, playerName));
            kingdoms.add(k);
        }
        return k;
    }

    public boolean sameKingdom(String a, String b) {
        Kingdom k = of(a);
        return k != null && k.members.containsKey(b);
    }

    /** A player alone in their own kingdom may join another; members of a shared one must leave first. */
    public boolean canJoin(String player) {
        Kingdom k = of(player);
        return k == null || k.members.size() == 1;
    }

    public boolean join(Kingdom target, String player, String playerName) {
        if (!kingdoms.contains(target) || !canJoin(player)) return false;
        Kingdom old = of(player);
        if (old != null) kingdoms.remove(old);
        target.members.put(player, playerName);
        return true;
    }

    /** Removes a member. The founder role passes on; an empty kingdom disappears. */
    public void remove(String player) {
        Kingdom k = of(player);
        if (k == null) return;
        k.members.remove(player);
        if (k.members.isEmpty()) kingdoms.remove(k);
        else if (k.founder.equals(player)) k.founder = k.members.keySet().iterator().next();
    }
}
