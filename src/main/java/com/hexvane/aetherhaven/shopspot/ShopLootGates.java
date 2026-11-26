package com.hexvane.aetherhaven.shopspot;

import com.hexvane.aetherhaven.reputation.VillagerReputationEntry;
import com.hexvane.aetherhaven.town.ResidentNpcRecord;
import com.hexvane.aetherhaven.town.TownPopulation;
import com.hexvane.aetherhaven.town.TownRecord;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;

/** A town read for {@link ShopLootTable.TownGates}: its level, and the best reputation any member has with a role. */
public final class ShopLootGates implements ShopLootTable.TownGates {
    private final TownRecord town;

    private ShopLootGates(@Nonnull TownRecord town) {
        this.town = town;
    }

    @Nonnull
    public static ShopLootTable.TownGates of(@Nonnull TownRecord town) {
        return new ShopLootGates(town);
    }

    @Override
    public int townLevel() {
        return TownPopulation.levelFor(TownPopulation.count(town));
    }

    @Override
    public int bestReputation(@Nonnull String npcRoleId) {
        int best = 0;
        for (ResidentNpcRecord resident : town.getResidentNpcRecords()) {
            if (resident == null || !npcRoleId.equals(resident.getNpcRoleId())) {
                continue;
            }
            UUID entity = resident.getLastEntityUuid();
            if (entity == null) {
                continue;
            }
            String key = entity.toString();
            for (Map<String, VillagerReputationEntry> byVillager : town.getPlayerVillagerReputation().values()) {
                VillagerReputationEntry entry = byVillager == null ? null : byVillager.get(key);
                if (entry != null) {
                    best = Math.max(best, entry.getReputation());
                }
            }
        }
        return best;
    }
}
