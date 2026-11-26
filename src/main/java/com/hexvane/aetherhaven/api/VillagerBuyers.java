package com.hexvane.aetherhaven.api;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Hook: a villager who buys things from the player. An addon says what a villager of a given NPC role pays for an
 * item; the base draws the selling page, takes the items, pays the gold coins and records the sale in the town log.
 *
 * <pre>
 * VillagerBuyers.register("CozyBugs_Naturalist", stack -&gt; Bugs.isJar(stack) ? OptionalInt.of(Bugs.price(stack)) : OptionalInt.empty());
 * </pre>
 *
 * The page is opened from the villager's dialogue with the action {@code {"type": "open_buy_page"}}. It lists every
 * stack the player carries that the villager prices, with its picture, and sells one item, a whole stack or
 * everything. It sells from the hotbar and the main bag (not a backpack or worn slots); coins that do not fit in the
 * bag fall at the player's feet.
 *
 * <p><b>The price</b> is in gold coins for ONE item of the stack handed to you; the base multiplies by the number
 * sold. You get the real stack, so the price may depend on what the stack carries (a bug's size, a tool's wear).
 * Return empty, zero or less for anything the villager does not buy. Prices are asked again at the moment of the
 * sale, on the server, so a page that has gone stale can never pay a wrong amount.
 *
 * <p><b>Rules.</b> A pricer runs on the world thread while the page is built and at each sale: read only, be quick,
 * never change the stack or the inventory. A pricer that throws is logged once and counts as "does not buy". Several
 * addons may register for one role; the first that prices a stack wins. With nothing registered for a role the
 * action tells the player the villager is not buying and nothing else changes.
 */
public final class VillagerBuyers {
    private static final Map<String, ProviderList<Pricer>> BY_ROLE = new ConcurrentHashMap<>();

    private VillagerBuyers() {}

    /** What a villager pays for one item of a stack. */
    @FunctionalInterface
    public interface Pricer {
        /**
         * @param stack a stack the player carries; never empty
         * @return gold coins for one item of it, or empty when the villager does not buy it
         */
        @Nonnull
        OptionalInt priceInGold(@Nonnull ItemStack stack);
    }

    /**
     * Registers what villagers of one NPC role buy.
     *
     * @param npcRoleId the villager's NPC role id, as in its villager definition (for example {@code CozyBugs_Naturalist})
     */
    @Nonnull
    public static AddonRegistration register(@Nonnull String npcRoleId, @Nonnull Pricer pricer) {
        String role = Objects.requireNonNull(npcRoleId, "npcRoleId").trim();
        if (role.isEmpty()) {
            throw new IllegalArgumentException("Give the NPC role id of the villager who buys");
        }
        Objects.requireNonNull(pricer, "pricer");
        ProviderList<Pricer> pricers = BY_ROLE.computeIfAbsent(role, r -> new ProviderList<>());
        return pricers.add(pricer);
    }

    /** Whether any addon has said what villagers of this role buy. */
    public static boolean hasBuyer(@Nullable String npcRoleId) {
        if (npcRoleId == null) {
            return false;
        }
        ProviderList<Pricer> pricers = BY_ROLE.get(npcRoleId.trim());
        return pricers != null && !pricers.isEmpty();
    }

    /**
     * What a villager of this role pays for one item of the stack: the first registered pricer with a price above
     * zero. Empty when nobody buys it. Base use, and safe for addons to call. Never throws.
     */
    @Nonnull
    public static OptionalInt price(@Nullable String npcRoleId, @Nullable ItemStack stack) {
        if (npcRoleId == null || ItemStack.isEmpty(stack)) {
            return OptionalInt.empty();
        }
        ProviderList<Pricer> pricers = BY_ROLE.get(npcRoleId.trim());
        if (pricers == null) {
            return OptionalInt.empty();
        }
        for (Pricer pricer : pricers.snapshot()) {
            try {
                OptionalInt price = pricer.priceInGold(stack);
                if (price != null && price.isPresent() && price.getAsInt() > 0) {
                    return price;
                }
            } catch (RuntimeException | LinkageError e) {
                AddonSafety.failed("villager buyer for " + npcRoleId, pricer, e);
            }
        }
        return OptionalInt.empty();
    }

    static void clearForTests() {
        BY_ROLE.clear();
    }
}
