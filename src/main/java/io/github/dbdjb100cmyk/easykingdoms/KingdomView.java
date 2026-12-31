package io.github.dbdjb100cmyk.easykingdoms;

import java.util.ArrayList;
import java.util.List;

/** A snapshot of what the kingdom screen shows. Sent from server to client as JSON. */
public final class KingdomView {
    public boolean open;
    public String me = "";
    public String name = "";
    public boolean ruler;
    public boolean shared;
    public String invitedTo; // null if there is no invitation
    public boolean invitedAsRuler;
    public final List<Member> members = new ArrayList<>();
    public final List<Town> towns = new ArrayList<>();
    public final List<Candidate> candidates = new ArrayList<>(); // online players who can be invited

    public boolean canPeace;
    public boolean canTruce;
    public final List<Province> provinces = new ArrayList<>();
    public boolean canWar;
    public boolean mustKeep; // has to pick the one settlement to keep
    public boolean waitingForWinner;
    public final List<String> decisions = new ArrayList<>(); // beaten members waiting for this player
    public String targetName; // village the player stands in, if it could be attacked
    public final List<WarInfo> wars = new ArrayList<>();

    public boolean mustRebel; // may only leave by rebelling
    public final List<RebellionInfo> rebellions = new ArrayList<>();

    public static final class RebellionInfo {
        public String target;
        public String rebelName;
        public String capitalName;
        public int capitalHp;
        public int minutesLeft;
        public String offer;
        public final List<FlagInfo> towns = new ArrayList<>();
    }

    public static final class FlagInfo {
        public String name;
        public int hp;
    }

    public static final class Province {
        public boolean bound;
        public boolean canSetSecession;
        public String name; // "kingdom" or the name of the province lord
        public final List<Relation> relations = new ArrayList<>();
    }

    public static final class Relation {
        public String name;
        public String status;
    }

    public static final class WarInfo {
        public String target;
        public String sourceName;
        public String targetName;
        public int sourceHp;
        public int targetHp;
        public int minutesLeft;
        public String offer;
    }

    public static final class Member {
        public String name;
        public boolean ruler;
        public boolean commander;
        public boolean diplomat;
    }

    public static final class Town {
        public String key;
        public String name;
        public String owner;
        public boolean capital;
        public int population;
    }

    public static final class Candidate {
        public String name;
        public boolean member;
    }
}
