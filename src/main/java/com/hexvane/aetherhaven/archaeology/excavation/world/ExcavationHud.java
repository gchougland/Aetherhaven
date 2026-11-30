package com.hexvane.aetherhaven.archaeology.excavation.world;

import com.hexvane.aetherhaven.archaeology.excavation.core.Board;
import com.hexvane.aetherhaven.archaeology.excavation.core.Condition;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitSite;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitSiteStore;
import com.hexvane.aetherhaven.town.TownManager;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The dig strip: a small walnut and parchment strip top centre while a member stands by an open pit. It shows the
 * numbers the pit cannot: Patience, probe charges, condition, and one line about the last stroke. Updated only when
 * something on it changes.
 */
public final class ExcavationHud {
    public static final String HUD_KEY = "Aetherhaven.DigStrip";
    static final String DOC = "Aetherhaven/DigStrip.ui";
    static final int PIPS = 12;
    private static final String L = ExcavationService.LANG;
    /** The last line each player saw, so the minute pass does not wipe it. */
    private static final Map<UUID, Message> LAST_LINE = new ConcurrentHashMap<>();

    private ExcavationHud() {}

    /** The strip layer itself. */
    static final class Strip extends CustomUIHud {
        @Nullable
        private String last;

        private final boolean diamond;

        Strip(@Nonnull PlayerRef playerRef, boolean diamond) {
            super(playerRef, HUD_KEY, 0);
            this.diamond = diamond;
        }

        @Override
        protected void build(@Nonnull UICommandBuilder b) {
            b.append(diamond ? "Aetherhaven/DigStrip_Diamond.ui" : DOC);
            b.set("#DigHeadPatience.TextSpans", Message.translation(L + "strip.patience"));
            b.set("#DigHeadProbes.TextSpans", Message.translation(L + "strip.probes"));
            b.set("#DigHeadCondition.TextSpans", Message.translation(L + "strip.condition"));
            last = null;
        }

        void show(@Nonnull String signature, @Nonnull UICommandBuilder commands) {
            if (signature.equals(last)) {
                return;
            }
            last = signature;
            update(false, commands);
        }
    }

    /** One selector per Patience pip and probe charge, written out so every selector the strip sends is readable. */
    static final String[] PIP_VISIBLE = {
        "#DigPip0.Visible", "#DigPip1.Visible", "#DigPip2.Visible", "#DigPip3.Visible", "#DigPip4.Visible", "#DigPip5.Visible",
        "#DigPip6.Visible", "#DigPip7.Visible", "#DigPip8.Visible", "#DigPip9.Visible", "#DigPip10.Visible", "#DigPip11.Visible"
    };
    static final String[] PROBE_VISIBLE = {"#DigProbe0.Visible", "#DigProbe1.Visible", "#DigProbe2.Visible"};

    /** Filled pips for this much Patience: one pip per two points, rounded up. */
    static int pips(int patience) {
        return Math.max(0, Math.min(PIPS, (patience + 1) / 2));
    }

    /** Text colour of a grade: bone, clay, rust, maroon. */
    @Nonnull
    static String gradeColour(@Nonnull Condition.Grade grade) {
        return switch (grade) {
            case PRISTINE -> "#5a4a2e";
            case FINE -> "#7a5530";
            case WORN -> "#8a4a22";
            case CHIPPED -> "#7a2430";
        };
    }

    /** Shows (or updates) the strip for this player and pit. */
    public static void show(@Nonnull Ref<EntityStore> ref, @Nonnull PitSite site, @Nonnull Message line) {
        if (!ref.isValid()) {
            return;
        }
        Store<EntityStore> store = ref.getStore();
        Player player = store.getComponent(ref, Player.getComponentType());
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        if (player == null || playerRef == null) {
            return;
        }
        LAST_LINE.put(playerRef.getUuid(), line);
        Board board = site.board();
        UICommandBuilder b = new UICommandBuilder();
        Strip hud = strip(player, playerRef);
        int full = pips(board.patience());
        for (int i = 0; i < PIP_VISIBLE.length; i++) {
            b.set(PIP_VISIBLE[i], i < full);
        }
        for (int i = 0; i < PROBE_VISIBLE.length; i++) {
            b.set(PROBE_VISIBLE[i], i < board.probesLeft());
        }
        b.set("#DigPatience.Text", board.patience() + "/" + Board.START_PATIENCE);
        Condition.Grade grade = Condition.grade(board.condition());
        b.set("#DigCondition.TextSpans", Message.translation(L + "strip.conditionValue")
            .param("grade", Message.translation(L + "grade." + grade.id()))
            .param("condition", Integer.toString(board.condition()))
            .color(hud.diamond ? switch (grade) {
                case PRISTINE -> "#f3e5c5";
                case FINE -> "#dfc38b";
                case WORN -> "#e8ae82";
                case CHIPPED -> "#f19791";
            } : gradeColour(grade)));
        String findItemId = site.findItemId();
        boolean shown = board.uncovered() && findItemId != null;
        b.set("#DigIcon.Visible", shown);
        if (shown) {
            b.set("#DigIcon.ItemId", findItemId);
        }
        b.set("#DigLine.TextSpans", line);
        String signature = site.id() + "|" + board.patience() + "|" + board.probesLeft() + "|" + board.condition() + "|" + shown
            + "|" + System.identityHashCode(line);
        hud.show(signature, b);
    }

    /** After the lift: the last line stays while the player is near, then the strip goes with the pit. */
    public static void finish(@Nonnull Ref<EntityStore> ref, @Nonnull Message line) {
        if (!ref.isValid()) {
            return;
        }
        Store<EntityStore> store = ref.getStore();
        Player player = store.getComponent(ref, Player.getComponentType());
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        if (player == null || playerRef == null) {
            return;
        }
        UICommandBuilder b = new UICommandBuilder();
        b.set("#DigLine.TextSpans", line);
        strip(player, playerRef).show("finished|" + System.identityHashCode(line), b);
        LAST_LINE.remove(playerRef.getUuid());
    }

    /** The minute pass: the strip for every member by an open pit, taken down for everyone else. */
    static void refresh(@Nonnull World world, @Nonnull PitSiteStore pits, @Nonnull TownManager tm) {
        for (PlayerRef playerRef : world.getPlayerRefs()) {
            Ref<EntityStore> ref = playerRef.getReference();
            if (ref == null || !ref.isValid()) {
                continue;
            }
            Player player = ref.getStore().getComponent(ref, Player.getComponentType());
            if (player == null) {
                continue;
            }
            PitSite near = ExcavationService.nearestOpen(pits, ref, playerRef.getUuid(), tm);
            if (near != null) {
                Message line = LAST_LINE.get(playerRef.getUuid());
                show(ref, near, line != null ? line : startLine(near.board()));
            } else if (player.getHudManager().getCustomHud(HUD_KEY) instanceof Strip) {
                player.getHudManager().removeCustomHud(playerRef, HUD_KEY);
                LAST_LINE.remove(playerRef.getUuid());
            }
        }
    }

    @Nonnull
    static Message startLine(@Nonnull Board board) {
        if (board.uncovered()) {
            return Message.translation(L + "strip.uncovered");
        }
        if (board.tired()) {
            return Message.translation(L + "strip.tired");
        }
        return Message.translation(L + "strip.start");
    }

    @Nonnull
    private static Strip strip(@Nonnull Player player, @Nonnull PlayerRef playerRef) {
        var styles = com.hexvane.aetherhaven.ui.PlayerUiStyle.available();
        boolean diamond = styles != null && styles.usesDiamond(playerRef);
        if (player.getHudManager().getCustomHud(HUD_KEY) instanceof Strip strip) {
            if (strip.diamond == diamond) {
                return strip;
            }
            player.getHudManager().removeCustomHud(playerRef, HUD_KEY);
        }
        Strip created = new Strip(playerRef, diamond);
        player.getHudManager().addCustomHud(playerRef, created);
        return created;
    }
}
