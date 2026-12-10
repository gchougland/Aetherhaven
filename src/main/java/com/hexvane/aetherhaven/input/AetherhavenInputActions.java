package com.hexvane.aetherhaven.input;

import com.hexvane.aetherhaven.ui.QuestJournalPage;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import javax.annotation.Nonnull;

/**
 * Aetherhaven's keyboard actions (Server/InputActions/Aetherhaven_*.json). Players rebind them under Settings,
 * Controls. Every press edge goes to {@link ToolActionRouter}, which hands it to the session or tool that wants it.
 *
 * <p>Input action events arrive on the player's world thread.
 */
public final class AetherhavenInputActions {
    /** Opens the Town Journal without the item. Default J. */
    public static final String JOURNAL = "Aetherhaven_Journal";
    /**
     * Opens the accessories page (rings and necklace) from anywhere. Default L, whose only vanilla default is the
     * Creative builder tools legend toggle (the same family as J and K, the legend page keys).
     */
    public static final String ACCESSORIES = "Aetherhaven_Accessories";
    /** Changes the held tool's mode, or the placement mode. Default T (G is vanilla's drop item). */
    public static final String TOOL_MODE = "Aetherhaven_Tool_Mode";
    /** Opens the held tool's menu (building picker, step list). Default N. */
    public static final String TOOL_MENU = "Aetherhaven_Tool_Menu";
    /** Turns what is being placed 90 degrees. Default R. */
    public static final String ROTATE = "Aetherhaven_Rotate";
    /** Raises what is being placed. Default E. */
    public static final String RAISE = "Aetherhaven_Raise";
    /** Lowers what is being placed. Default Q. */
    public static final String LOWER = "Aetherhaven_Lower";
    /** Builds or continues. Default Y. */
    public static final String CONFIRM = "Aetherhaven_Confirm";
    /** Goes back one step or undoes. Default Backspace. */
    public static final String BACK = "Aetherhaven_Back";
    /** Clears what is being placed, or leaves the session. Default Delete (X is vanilla's emote wheel). */
    public static final String CANCEL = "Aetherhaven_Cancel";
    /** Next style. Default ] (V is vanilla's camera mode). */
    public static final String STYLE = "Aetherhaven_Style";
    /** Next option (width and the like). Default [. */
    public static final String OPTION = "Aetherhaven_Option";
    /** Cycles own view and the overhead views while placing. Default C. */
    public static final String CAMERA = "Aetherhaven_Camera";

    /** Moves what is being placed one step away from the player (the player stands still meanwhile). Default W. */
    public static final String NUDGE_FORWARD = "Aetherhaven_Nudge_Forward";
    /** Moves what is being placed one step towards the player. Default S. */
    public static final String NUDGE_BACK = "Aetherhaven_Nudge_Back";
    /** Moves what is being placed one step to the player's left. Default A. */
    public static final String NUDGE_LEFT = "Aetherhaven_Nudge_Left";
    /** Moves what is being placed one step to the player's right. Default D. */
    public static final String NUDGE_RIGHT = "Aetherhaven_Nudge_Right";

    /** Pans the overhead camera north while placing. Default Up arrow. */
    public static final String PAN_FORWARD = "Aetherhaven_Pan_Forward";
    /** Pans the overhead camera south. Default Down arrow. */
    public static final String PAN_BACK = "Aetherhaven_Pan_Back";
    /** Pans the overhead camera west. Default Left arrow. */
    public static final String PAN_LEFT = "Aetherhaven_Pan_Left";
    /** Pans the overhead camera east. Default Right arrow. */
    public static final String PAN_RIGHT = "Aetherhaven_Pan_Right";
    /** Brings the overhead camera closer. Default =. */
    public static final String ZOOM_IN = "Aetherhaven_Zoom_In";
    /** Takes the overhead camera further away. Default -. */
    public static final String ZOOM_OUT = "Aetherhaven_Zoom_Out";

    /** Every Aetherhaven action, in the order windows list them. Each has a JSON file of the same id. */
    public static final List<String> ALL = List.of(
        NUDGE_FORWARD, NUDGE_LEFT, NUDGE_BACK, NUDGE_RIGHT, TOOL_MODE, TOOL_MENU, ROTATE, RAISE, LOWER, CONFIRM, BACK, CANCEL, STYLE, OPTION, CAMERA, PAN_FORWARD, PAN_LEFT, PAN_BACK, PAN_RIGHT, ZOOM_IN, ZOOM_OUT, JOURNAL, ACCESSORIES
    );

    private AetherhavenInputActions() {
    }

    public static void register(@Nonnull JavaPlugin plugin) {
        for (String id : ALL) {
            plugin.registerInputAction(PlayerInputActionEvent.Started.class, id,
                e -> route(e, ToolActionRouter.Phase.STARTED));
            plugin.registerInputAction(PlayerInputActionEvent.Completed.class, id,
                e -> route(e, ToolActionRouter.Phase.COMPLETED));
            plugin.registerInputAction(PlayerInputActionEvent.Canceled.class, id,
                e -> route(e, ToolActionRouter.Phase.CANCELED));
        }
        ToolActionRouter.register(JOURNAL, ToolActionRouter.GLOBAL, "journal", AetherhavenInputActions::openJournal);
        plugin.getEventRegistry().registerGlobal(PlayerDisconnectEvent.class,
            e -> ToolActionRouter.forget(e.getPlayerRef().getUuid()));
    }

    private static void route(@Nonnull PlayerInputActionEvent event, @Nonnull ToolActionRouter.Phase phase) {
        Ref<EntityStore> ref = event.getPlayerRef();
        Player player = event.getPlayer();
        PlayerRef playerRef = event.getPlayerRefComponent();
        if (ref == null || !ref.isValid() || player == null || playerRef == null) {
            return;
        }
        ToolActionRouter.dispatch(new ToolActionRouter.Press(event.getActionId(), phase, ref, ref.getStore(), player, playerRef));
    }

    private static boolean openJournal(@Nonnull ToolActionRouter.Press press) {
        if (!press.started()) {
            return false;
        }
        if (press.player().getPageManager().getCustomPage() != null) {
            return false;
        }
        press.player().getPageManager().openCustomPage(press.ref(), press.store(), new QuestJournalPage(press.playerRef()));
        return true;
    }
}
