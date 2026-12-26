package hu.mcaorszag;

/** A békés foglalás szabályai. Nem függ a Minecrafttól, így külön is tesztelhető. */
public final class ClaimRules {
    public enum Result { OK, ALREADY_YOURS, RANK_TOO_LOW, WAR_CONQUERED, OWNER_OFFLINE, OWNER_STRONGER }

    /** A rangok sorszáma az MCA-ban: 0 Outlaw, 1 Peasant, 2 Merchant, 3 Noble, 4 Mayor, 5 Monarch. */
    public static final int MERCHANT = 2;

    public static Result check(boolean unowned, boolean yours, boolean warConquered, boolean ownerOnline,
                               int myRank, int myHearts, int ownerRank, int ownerHearts) {
        if (yours) return Result.ALREADY_YOURS;
        if (warConquered) return Result.WAR_CONQUERED;
        if (myRank < MERCHANT) return Result.RANK_TOO_LOW;
        if (unowned) return Result.OK;
        if (!ownerOnline) return Result.OWNER_OFFLINE;
        if (myRank > ownerRank) return Result.OK;
        if (myRank == ownerRank && myHearts > ownerHearts) return Result.OK;
        return Result.OWNER_STRONGER;
    }
}
