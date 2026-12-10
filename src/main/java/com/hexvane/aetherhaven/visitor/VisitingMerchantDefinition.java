package com.hexvane.aetherhaven.visitor;

import com.hexvane.aetherhaven.hud.AetherhavenCalendar.Season;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One visiting merchant: the NPC role it arrives as, the seasons it comes in, the chance each such day that it does,
 * and the hours it stays (it leaves at {@code endHour}).
 */
public record VisitingMerchantDefinition(
    @Nonnull String id,
    @Nonnull String npcRoleId,
    @Nonnull Set<Season> seasons,
    int chancePercent,
    int startHour,
    int endHour,
    @Nullable String arrivalLangKey
) {
    public VisitingMerchantDefinition {
        seasons = Set.copyOf(seasons);
    }
}
