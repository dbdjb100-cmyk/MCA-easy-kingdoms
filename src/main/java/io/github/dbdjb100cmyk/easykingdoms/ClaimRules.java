package io.github.dbdjb100cmyk.easykingdoms;

/** Rules of peaceful (popularity based) takeover. Has no Minecraft code, so it can be tested alone. */
public final class ClaimRules {
    public enum Result { OK, ALREADY_YOURS, SAME_KINGDOM, RANK_TOO_LOW, WAR_CONQUERED, OWNER_OFFLINE, OWNER_TOO_HIGH, OWNER_STRONGER }

    /** MCA rank order: 0 Outlaw, 1 Peasant, 2 Merchant, 3 Noble, 4 Mayor, 5 Monarch. */
    public static final int MERCHANT = 2;

    public static Result check(boolean unowned, boolean yours, boolean warConquered, boolean ownerOnline, boolean sameKingdom,
                               int myRank, int myHearts, int ownerRank, int ownerHearts) {
        if (yours) return Result.ALREADY_YOURS;
        if (sameKingdom) return Result.SAME_KINGDOM;
        if (warConquered) return Result.WAR_CONQUERED;
        if (myRank < MERCHANT) return Result.RANK_TOO_LOW;
        if (unowned) return Result.OK;
        if (!ownerOnline) return Result.OWNER_OFFLINE;
        if (ownerRank > MERCHANT) return Result.OWNER_TOO_HIGH;
        if (myRank > ownerRank) return Result.OK;
        if (myRank == ownerRank && myHearts > ownerHearts) return Result.OK;
        return Result.OWNER_STRONGER;
    }
}
