package com.hexvane.aetherhaven.ui;

import com.hexvane.aetherhaven.questboard.QuestBoardSlotRecord;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The Diamond UI quest board (QuestBoardPage_Diamond.ui, QuestBoardCard_Diamond.ui, QuestBoardItemSlot_Diamond.ui).
 * The Diamond documents keep every id of the classic ones, so {@link QuestBoardPage} and {@link WorldQuestBoardPage}
 * send the same commands to both; this holds what only the Diamond board draws: the kind of each quest (a coloured
 * band and an item picture) and the Diamond rank letters.
 */
public final class QuestBoardDiamond {
    public static final String KIND_HUNT = "hunt";
    public static final String KIND_RAID = "raid";
    public static final String KIND_RESCUE = "rescue";
    public static final String KIND_MINE = "mine";
    public static final String KIND_SUPPLY = "supply";

    /** The rank letters drawn for the Diamond UI (AetherWalk/RK_*.png); any other rank keeps the catalog's icon. */
    static final List<String> LETTERS = List.of("E", "D", "C", "B", "A", "S", "SS", "SSS");

    private QuestBoardDiamond() {}

    /** Whether this player sees the Diamond board: the Diamond UI style, with its quest board switch on. */
    public static boolean wanted(@Nullable PlayerRef player) {
        PlayerUiStyle styles = PlayerUiStyle.available();
        return player != null && styles != null && styles.usesDiamondQuestBoard(player);
    }

    @Nonnull
    public static String kind(@Nonnull QuestBoardSlotRecord slot) {
        return kind(slot.isRescueQuest(), slot.isRaidQuest(), slot.isMineQuest(), slot.isHuntQuest());
    }

    /** Same order as the card's requested label: rescue, raid, mining, hunt, and everything else is a supply run. */
    @Nonnull
    static String kind(boolean rescue, boolean raid, boolean mine, boolean hunt) {
        if (rescue) return KIND_RESCUE;
        if (raid) return KIND_RAID;
        if (mine) return KIND_MINE;
        if (hunt) return KIND_HUNT;
        return KIND_SUPPLY;
    }

    /** The picture beside the requested label. */
    @Nonnull
    public static String kindIcon(@Nonnull String kind) {
        return switch (kind) {
            case KIND_HUNT -> "Weapon_Sword_Iron";
            case KIND_RAID -> "Weapon_Shield_Iron";
            case KIND_RESCUE -> "Aetherhaven_Lockpick";
            case KIND_MINE -> "Tool_Pickaxe_Iron";
            default -> "Furniture_Village_Crate";
        };
    }

    /** The colour of the band across the top of the notice. */
    @Nonnull
    static String kindColor(@Nonnull String kind) {
        return switch (kind) {
            case KIND_HUNT -> "#b5524b";
            case KIND_RAID -> "#c47a3f";
            case KIND_RESCUE -> "#7b93b8";
            case KIND_MINE -> "#a39885";
            default -> "#86a05c";
        };
    }

    @Nonnull
    public static PatchStyle kindBand(@Nonnull String kind) {
        return new PatchStyle(Value.of("Aetherhaven/AetherWalk/QB_Top.png")).setColor(Value.of(kindColor(kind)));
    }

    /** The card's text column (QuestBoardCard_Diamond.ui @QbInner): the title's width when a notice has no portrait or rank. */
    static final int TITLE_FULL_WIDTH = 320;

    /** A world board notice has no giver portrait or rank: the title takes the whole header. */
    @Nonnull
    public static Anchor fullTitle() {
        Anchor a = new Anchor();
        a.setWidth(Value.of(TITLE_FULL_WIDTH));
        return a;
    }

    /** The Diamond rank letter for a rank id, or {@code fallback} (the catalog's own icon) for a rank it has none for. */
    @Nonnull
    public static String rankIcon(@Nullable String rankId, @Nonnull String fallback) {
        String id = rankId == null ? "" : rankId.trim().toUpperCase(Locale.ROOT);
        return LETTERS.contains(id) ? "UI/Custom/Aetherhaven/AetherWalk/RK_" + id.toLowerCase(Locale.ROOT) + ".png" : fallback;
    }
}
