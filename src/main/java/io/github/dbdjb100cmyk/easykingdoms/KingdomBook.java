package io.github.dbdjb100cmyk.easykingdoms;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Who belongs to which kingdom, and with what role. Rulers are all equal; every other
 * member keeps their own settlements and can get extra titles from a ruler.
 * Has no Minecraft code, so it can be tested alone.
 */
public final class KingdomBook {
    public static final class Kingdom {
        public String name;
        public String capital; // settlement key, "" if none
        public final Map<String, String> members = new LinkedHashMap<>(); // uuid -> player name
        public final Set<String> rulers = new LinkedHashSet<>();
        public final Set<String> commanders = new LinkedHashSet<>(); // may start wars
        public final Set<String> diplomats = new LinkedHashSet<>(); // peace, truce, relations
        /** Members whose province may only leave by rebelling. */
        public final Set<String> bound = new LinkedHashSet<>();
        /** "province|player" -> friend, neutral or enemy; an empty province means the whole kingdom. */
        public final Map<String, String> relations = new LinkedHashMap<>();

        public Kingdom(String founder, String name, String capital, Map<String, String> members,
                       List<String> rulers, List<String> commanders, List<String> diplomats,
                       Map<String, String> relations, List<String> bound) {
            this.name = name;
            this.capital = capital;
            this.members.putAll(members);
            this.rulers.addAll(rulers);
            // Saves from 0.3 only have a single founder
            if (this.rulers.isEmpty() && members.containsKey(founder)) this.rulers.add(founder);
            this.commanders.addAll(commanders);
            this.diplomats.addAll(diplomats);
            this.relations.putAll(relations);
            this.bound.addAll(bound);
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
            k = new Kingdom(player, playerName, "", Map.of(player, playerName), List.of(), List.of(), List.of(), Map.of(), List.of());
            kingdoms.add(k);
        }
        return k;
    }

    public boolean sameKingdom(String a, String b) {
        Kingdom k = of(a);
        return k != null && k.members.containsKey(b);
    }

    /**
     * How a visitor is treated in a settlement of that owner. The villages of a member who is
     * not a ruler form a province; its own setting beats the kingdom wide one.
     */
    public String relation(String owner, String visitor, String fallback) {
        Kingdom k = of(owner);
        if (owner.equals(visitor)) return "friend";
        if (k == null) return fallback;
        if (k.members.containsKey(visitor)) return "friend";
        String value = k.rulers.contains(owner) ? null : k.relations.get(owner + "|" + visitor);
        if (value == null) value = k.relations.get("|" + visitor);
        return value == null ? fallback : value;
    }

    /** province "" is the whole kingdom. Lords only rule their own province. */
    public boolean canSetRelation(String actor, String province) {
        Kingdom k = of(actor);
        if (k == null || k.rulers.contains(actor) || k.diplomats.contains(actor)) return true;
        return province.equals(actor);
    }

    /** Rulers and diplomats decide how a province may leave; a diplomat not about their own. */
    public boolean canSetSecession(String actor, String member) {
        Kingdom k = of(actor);
        if (k == null || !k.members.containsKey(member) || k.rulers.contains(member)) return false;
        return k.rulers.contains(actor) || k.diplomats.contains(actor) && !actor.equals(member);
    }

    /** True if this member may not simply walk out with settlements. */
    public boolean isBound(String player) {
        Kingdom k = of(player);
        return k != null && !k.rulers.contains(player) && k.bound.contains(player);
    }

    public boolean canOfferPeace(String player) {
        Kingdom k = of(player);
        return k == null || k.rulers.contains(player) || k.diplomats.contains(player);
    }

    public boolean canOfferTruce(String player) {
        Kingdom k = of(player);
        return canOfferPeace(player) || k.commanders.contains(player);
    }

    /** A player without a kingdom counts as their own ruler. */
    public boolean isRuler(String player) {
        Kingdom k = of(player);
        return k == null || k.rulers.contains(player);
    }

    public boolean canStartWar(String player) {
        Kingdom k = of(player);
        return k == null || k.rulers.contains(player) || k.commanders.contains(player);
    }

    /** A player alone in their own kingdom may join another; members of a shared one must leave first. */
    public boolean canJoin(String player) {
        Kingdom k = of(player);
        return k == null || k.members.size() == 1;
    }

    /** Also used to raise a member to co-ruler. */
    public boolean join(Kingdom target, String player, String playerName, boolean asRuler) {
        if (!kingdoms.contains(target)) return false;
        if (!target.members.containsKey(player)) {
            if (!canJoin(player)) return false;
            Kingdom old = of(player);
            if (old != null) kingdoms.remove(old);
            target.members.put(player, playerName);
        }
        if (asRuler) {
            target.rulers.add(player);
            target.bound.remove(player);
        }
        return true;
    }

    /** Removes a member. If no ruler stays, another member takes over; an empty kingdom disappears. */
    public void remove(String player) {
        Kingdom k = of(player);
        if (k == null) return;
        k.members.remove(player);
        k.rulers.remove(player);
        k.commanders.remove(player);
        k.diplomats.remove(player);
        k.bound.remove(player);
        if (k.members.isEmpty()) kingdoms.remove(k);
        else if (k.rulers.isEmpty()) k.rulers.add(k.members.keySet().iterator().next());
    }
}
