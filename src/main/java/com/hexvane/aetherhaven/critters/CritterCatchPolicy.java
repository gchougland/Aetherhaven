package com.hexvane.aetherhaven.critters;

import java.util.Locale;
import java.util.random.RandomGenerator;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The rules of the Critter Net, free of the engine so they can be tested. A creature can be caught only when the
 * catalog lists its role and nothing ties it to a town: never a villager, townsfolk, guard, barn or tamed animal.
 */
public final class CritterCatchPolicy {
    private CritterCatchPolicy() {}

    /** What the engine knows about the creature the net touched. */
    public record Target(
        @Nullable String roleId,
        boolean townVillager,
        boolean townsfolk,
        boolean barnAnimal,
        boolean invulnerable,
        boolean player,
        boolean modSpawned,
        boolean dead
    ) {}

    public enum Outcome {
        /** Caught: remove the creature and give its item. */
        CAUGHT,
        /** A catchable creature that slipped away this swing. */
        ESCAPED,
        /** Not something the net can catch (unknown creature, or not listed). */
        NOT_A_CRITTER,
        /** Belongs to a town, a barn or a player: never caught. */
        PROTECTED
    }

    /** Roles that are never catchable whatever a data file says: tamed animals and the mod's own NPCs. */
    public static boolean isProtectedRole(@Nullable String roleId) {
        if (roleId == null || roleId.isBlank()) {
            return true;
        }
        String r = roleId.toLowerCase(Locale.ROOT);
        return r.startsWith("tamed_")
            || r.contains("_tamed")
            || r.startsWith("aetherhaven")
            || r.startsWith("temple_")
            || r.contains("villager")
            || r.contains("guard");
    }

    /** Whether anything ties this creature to a town, a barn or a player, or it is a corpse waiting to be removed. */
    public static boolean isProtected(@Nonnull Target target) {
        return target.dead()
            || target.player()
            || target.townVillager()
            || target.townsfolk()
            || target.barnAnimal()
            || target.invulnerable()
            || target.modSpawned()
            || isProtectedRole(target.roleId());
    }

    /**
     * Whether the net may catch at a spot: always in the wild, inside a town only for its members. A town's ranch
     * breeding birds and park critters are plain wild roles, so the town is what protects them from other players.
     */
    public static boolean townAllowsCatch(boolean insideTown, boolean playerBelongsToThatTown) {
        return !insideTown || playerBelongsToThatTown;
    }

    /** The result of one swing of the net. {@code random} decides only between caught and escaped. */
    @Nonnull
    public static Outcome swing(@Nonnull CritterCatalog catalog, @Nonnull Target target, @Nonnull RandomGenerator random) {
        return swing(catalog, target, random, 0.0);
    }

    /** One swing with {@code bonusChance} added to the creature's catch chance (another mod's better net). */
    @Nonnull
    public static Outcome swing(
        @Nonnull CritterCatalog catalog, @Nonnull Target target, @Nonnull RandomGenerator random, double bonusChance
    ) {
        if (isProtected(target)) {
            return Outcome.PROTECTED;
        }
        CritterCatalog.Entry entry = catalog.byRole(target.roleId());
        if (entry == null) {
            return Outcome.NOT_A_CRITTER;
        }
        return random.nextDouble() < entry.catchChance() + bonusChance ? Outcome.CAUGHT : Outcome.ESCAPED;
    }

    /** Whether a held item can set its creature free: it must be a listed critter whose role is not protected. */
    @Nullable
    public static CritterCatalog.Entry releasable(@Nonnull CritterCatalog catalog, @Nullable String itemId) {
        CritterCatalog.Entry entry = catalog.byItem(itemId);
        return entry == null || isProtectedRole(entry.roleId()) ? null : entry;
    }
}
