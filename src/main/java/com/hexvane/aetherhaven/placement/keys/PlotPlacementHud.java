package com.hexvane.aetherhaven.placement.keys;

import com.hexvane.aetherhaven.input.AetherhavenInputActions;
import com.hexvane.aetherhaven.input.ToolHudKeyRows;
import com.hexvane.aetherhaven.input.ToolKeyLabels;
import com.hexvane.aetherhaven.placement.PlotPlacementSession;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The top-left window while placing a building with the staff. Info only: the building, the mode, whether it fits, and
 * one key-cap row per thing the player can do in this mode.
 */
public final class PlotPlacementHud extends CustomUIHud {
    public static final String HUD_KEY = "AetherhavenPlotPlacement";
    static final String DOCUMENT = "Aetherhaven/PlotPlacementHud.ui";
    static final String DOCUMENT_DIAMOND = "Aetherhaven/PlotPlacementHud_Diamond.ui";
    static final String LANG = "aetherhaven_placement.hud.";
    private static final String CONTROLS = "aetherhaven_controls.";
    private static final String ROWS = "#PlacementRows";

    private final boolean diamond;

    PlotPlacementHud(@Nonnull PlayerRef playerRef, boolean diamond) {
        super(playerRef, HUD_KEY, 0);
        this.diamond = diamond;
    }

    boolean isDiamond() {
        return diamond;
    }

    @Override
    protected void build(@Nonnull UICommandBuilder commandBuilder) {
        commandBuilder.append(diamond ? DOCUMENT_DIAMOND : DOCUMENT);
    }

    /** What the window shows, read from the session on the world thread. */
    record View(
        @Nonnull String buildingName,
        @Nonnull PlotPlacementSession.ControlMode mode,
        boolean moving,
        boolean confirmArmed,
        @Nullable String problem,
        boolean severalBuildings,
        boolean lastOverheadAngle
    ) {
        @Nonnull
        static View of(@Nonnull PlotPlacementSession session, @Nonnull String buildingName, boolean severalBuildings) {
            String problem = session.getCommitError() != null && !session.getCommitError().isEmpty()
                ? session.getCommitError()
                : session.getValidationError();
            boolean lastAngle = session.getOverheadAngle() + 1
                >= com.hexvane.aetherhaven.placement.PlotPlacementCameraUtil.OVERHEAD_PITCHES.length;
            return new View(buildingName, session.getControlMode(), session.isMoveMode(), session.isConfirmArmed(), problem,
                severalBuildings, lastAngle);
        }
    }

    void refresh(@Nonnull View view) {
        UICommandBuilder b = new UICommandBuilder();
        commands(b, view, diamond);
        update(false, b);
    }

    /** Every command a refresh sends, kept apart so a check can render exactly what the client gets. */
    static void commands(@Nonnull UICommandBuilder b, @Nonnull View view, boolean diamond) {
        b.set("#PlacementHudTitle.TextSpans", Message.translation(LANG + "title"));
        b.set("#PlacementBuilding.Text", view.buildingName());
        String mode = view.mode().name().toLowerCase();
        b.set("#PlacementMode.TextSpans", Message.translation(LANG + "mode." + mode));
        Message status;
        String statusColor;
        if (view.confirmArmed()) {
            status = Message.translation(LANG + "status.armed");
            statusColor = "#e8c47a";
        } else if (view.problem() != null) {
            status = Message.raw(view.problem());
            statusColor = "#efa18c";
        } else {
            status = Message.translation(LANG + "status.ok");
            statusColor = diamond ? "#a8c48a" : "#9fd39a";
        }
        b.set("#PlacementStatus.TextSpans", status.color(statusColor));

        b.clear(ROWS);
        int i = 0;
        boolean frozen = view.mode() != PlotPlacementSession.ControlMode.WALK;
        if (frozen) {
            i = ToolHudKeyRows.appendKeys(b, ROWS, i, diamond, "", nudgeCaps(),
                Message.translation(LANG + "row.nudge.name"), Message.translation(LANG + "row.nudge." + mode));
        } else {
            i = ToolHudKeyRows.appendAction(b, ROWS, i, diamond, AetherhavenInputActions.BACK,
                Message.translation(LANG + "row.bring.name"), Message.translation(LANG + "row.bring.desc"));
        }
        boolean overhead = view.mode() == PlotPlacementSession.ControlMode.OVERHEAD;
        if (overhead) {
            i = ToolHudKeyRows.appendKeys(b, ROWS, i, diamond, "", panCaps(),
                Message.translation(LANG + "row.pan.name"), Message.translation(LANG + "row.pan.desc"));
            i = ToolHudKeyRows.appendKeys(b, ROWS, i, diamond, "", pairCaps(AetherhavenInputActions.ZOOM_OUT, AetherhavenInputActions.ZOOM_IN),
                Message.translation(LANG + "row.zoom.name"), Message.translation(LANG + "row.zoom.desc"));
        }
        i = ToolHudKeyRows.appendKeys(b, ROWS, i, diamond, "", pairCaps(AetherhavenInputActions.LOWER, AetherhavenInputActions.RAISE),
            Message.translation(LANG + "row.height.name"), Message.translation(LANG + "row.height.desc"));
        i = action(b, i, diamond, AetherhavenInputActions.ROTATE, "rotate", "row.rotate");
        i = ToolHudKeyRows.appendAction(b, ROWS, i, diamond, AetherhavenInputActions.TOOL_MODE,
            Message.translation(CONTROLS + "toolMode.name"),
            Message.translation(LANG + "row.mode").param("mode",
                Message.translation(LANG + "modeName." + PlacementModes.afterModeKey(view.mode()).name().toLowerCase())));
        i = action(b, i, diamond, AetherhavenInputActions.CAMERA, "camera",
            !overhead ? "row.camera.overhead" : view.lastOverheadAngle() ? "row.camera.leave" : "row.camera.angle");
        if (view.severalBuildings()) {
            i = ToolHudKeyRows.appendAction(b, ROWS, i, diamond, AetherhavenInputActions.STYLE,
                Message.translation(LANG + "row.building.name"), Message.translation(LANG + "row.building.desc"));
        }
        i = ToolHudKeyRows.appendAction(b, ROWS, i, diamond, AetherhavenInputActions.CONFIRM,
            Message.translation(CONTROLS + "confirm.name"),
            Message.translation(LANG + (view.moving() ? "row.confirm.move" : "row.confirm.build")));
        ToolHudKeyRows.appendAction(b, ROWS, i, diamond, AetherhavenInputActions.CANCEL,
            Message.translation(CONTROLS + "cancel.name"), Message.translation(LANG + "row.cancel"));
        b.set("#PlacementNote.TextSpans", Message.translation(LANG + "note"));
    }

    private static int action(@Nonnull UICommandBuilder b, int i, boolean diamond, @Nonnull String actionId,
                              @Nonnull String controlsKey, @Nonnull String descKey) {
        return ToolHudKeyRows.appendAction(b, ROWS, i, diamond, actionId,
            Message.translation(CONTROLS + controlsKey + ".name"), Message.translation(LANG + descKey));
    }


    /** The four nudge keys in one cap: "WASD" when each is a single character, else spaced. */
    @Nonnull
    static String nudgeCaps() {
        return joinCaps(AetherhavenInputActions.NUDGE_FORWARD, AetherhavenInputActions.NUDGE_LEFT,
            AetherhavenInputActions.NUDGE_BACK, AetherhavenInputActions.NUDGE_RIGHT);
    }

    /** The four pan keys in one cap; the default arrows read "Arrows". */
    @Nonnull
    static String panCaps() {
        String[] actions = {AetherhavenInputActions.PAN_FORWARD, AetherhavenInputActions.PAN_LEFT,
            AetherhavenInputActions.PAN_BACK, AetherhavenInputActions.PAN_RIGHT};
        String joined = joinCaps(actions);
        return joined.equals("Up Left Down Right") ? "Arrows" : joined;
    }

    @Nonnull
    static String pairCaps(@Nonnull String first, @Nonnull String second) {
        return ToolKeyLabels.of(first) + " / " + ToolKeyLabels.of(second);
    }

    @Nonnull
    private static String joinCaps(@Nonnull String... actions) {
        StringBuilder out = new StringBuilder();
        boolean allSingle = true;
        String[] labels = new String[actions.length];
        for (int k = 0; k < actions.length; k++) {
            labels[k] = ToolKeyLabels.of(actions[k]);
            allSingle &= labels[k].length() == 1;
        }
        for (String label : labels) {
            if (!allSingle && !out.isEmpty()) {
                out.append(' ');
            }
            out.append(label);
        }
        return out.toString();
    }
}
