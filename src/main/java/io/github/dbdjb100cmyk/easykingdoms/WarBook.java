package io.github.dbdjb100cmyk.easykingdoms;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * All wars, waiting times and peace treaties. Settlements are identified by their key.
 * Has no Minecraft code, so it can be tested alone.
 */
public final class WarBook {
    public static final class War {
        public String source, target; // settlement keys
        public String sourceName, targetName;
        public String attacker, attackerName; // who declared it
        public long elapsedMillis; // does not grow while the war is paused
        public float sourceHp, targetHp, sourceMax, targetMax;
        public String sourceFlag = "", targetFlag = ""; // entity uuids, "" until the flag is placed
        public String offer = ""; // "", "peace" or "truce"
        public boolean offerFromAttacker;
    }

    /** A settlement has to wait until one of its rulers or its owner has been online long enough. */
    public static final class Cooldown {
        public String settlement;
        public boolean attack; // true: cannot start wars, false: cannot be attacked
        public Map<String, Long> onlineMillis = new HashMap<>();
    }

    public static final class Treaty {
        public String a, b;
        public long until; // wall clock time
    }

    /** A member of a kingdom that lost its capital, and has not been dealt with yet. */
    public static final class Surrender {
        public String loser, loserName;
        public String winner, winnerName;
        public boolean awaitingWinner; // the winner decides if a simple member may keep everything
        public long waitedMillis; // only grows while the one who has to decide is online
    }

    public static final class Flag {
        public String key, name; // the settlement
        public String entity = "";
        public float hp, max;

        public boolean fallen() {
            return hp <= 0;
        }
    }

    /** A province fighting to leave: all its settlements against the capital. */
    public static final class Rebellion {
        public String rebel, rebelName;
        public boolean wasCommander, wasDiplomat; // given back if the province stays
        public Flag capital;
        public final List<Flag> towns = new ArrayList<>();
        public long elapsedMillis;
        public String offer = ""; // "", "peace" or "truce"
        public boolean offerFromRebel;

        public long standing() {
            return towns.stream().filter(t -> !t.fallen()).count();
        }
    }

    public enum Ending {
        VICTORY, CRUSHED, TIMEOUT, PEACE, TRUCE;

        /** Does the lord return to the kingdom? A winner, a crushed rebel and a peace partner do not. */
        public boolean lordReturns() {
            return this == TIMEOUT || this == TRUCE;
        }
    }

    public final List<Rebellion> rebellions = new ArrayList<>();

    /** How the fight ends on its own, or null while it goes on. */
    public static Ending endingOf(Rebellion r, long durationMillis) {
        if (r.standing() == 0) return Ending.CRUSHED;
        if (r.capital.fallen()) return Ending.VICTORY;
        return r.elapsedMillis >= durationMillis ? Ending.TIMEOUT : null;
    }

    public Rebellion rebellionOf(String settlement) {
        for (Rebellion r : rebellions) {
            if (r.capital.key.equals(settlement) || r.towns.stream().anyMatch(t -> t.key.equals(settlement))) return r;
        }
        return null;
    }

    /** In a war or a rebellion. */
    public boolean busy(String settlement) {
        return warOf(settlement) != null || rebellionOf(settlement) != null;
    }

    /** The flag of a rebellion with that entity id, or null. */
    public Flag rebellionFlag(String entity) {
        for (Rebellion r : rebellions) {
            if (r.capital.entity.equals(entity)) return r.capital;
            for (Flag t : r.towns) {
                if (t.entity.equals(entity)) return t;
            }
        }
        return null;
    }

    public final List<Surrender> surrenders = new ArrayList<>();
    public final Map<String, String> lastKept = new HashMap<>(); // settlement -> owner
    public final List<War> wars = new ArrayList<>();
    public final List<Cooldown> cooldowns = new ArrayList<>();
    public final List<Treaty> treaties = new ArrayList<>();
    public final List<String> oldFlags = new ArrayList<>(); // flags still to be removed from the world

    /** The war the settlement takes part in, or null. */
    public War warOf(String settlement) {
        for (War w : wars) {
            if (w.source.equals(settlement) || w.target.equals(settlement)) return w;
        }
        return null;
    }

    public Surrender surrenderOf(String loser) {
        for (Surrender s : surrenders) {
            if (s.loser.equals(loser)) return s;
        }
        return null;
    }

    /** True for the only settlement a player was allowed to keep, as long as it stays the only one. */
    public boolean isProtected(String settlement, String owner, int ownedCount) {
        return ownedCount == 1 && owner.equals(lastKept.get(settlement));
    }

    public boolean onCooldown(String settlement, boolean attack) {
        return cooldowns.stream().anyMatch(c -> c.attack == attack && c.settlement.equals(settlement));
    }

    public void addCooldown(String settlement, boolean attack) {
        cooldowns.removeIf(c -> c.attack == attack && c.settlement.equals(settlement));
        Cooldown c = new Cooldown();
        c.settlement = settlement;
        c.attack = attack;
        cooldowns.add(c);
    }

    /** Adds online time of one player; the cooldown ends when that player reaches the goal. */
    public void countOnline(Cooldown cooldown, String player, long millis, long goal) {
        long total = cooldown.onlineMillis.merge(player, millis, Long::sum);
        if (total >= goal) cooldowns.remove(cooldown);
    }

    public void addTreaty(String a, String b, long until) {
        Treaty t = new Treaty();
        t.a = a;
        t.b = b;
        t.until = until;
        treaties.add(t);
    }

    public boolean atPeace(String a, String b, long now) {
        treaties.removeIf(t -> t.until <= now);
        return treaties.stream().anyMatch(t -> t.a.equals(a) && t.b.equals(b) || t.a.equals(b) && t.b.equals(a));
    }
}
