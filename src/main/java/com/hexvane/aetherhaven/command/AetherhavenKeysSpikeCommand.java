package com.hexvane.aetherhaven.command;

import com.hexvane.aetherhaven.ModScheduler;
import com.hexvane.aetherhaven.input.AetherhavenInputActions;
import com.hexvane.aetherhaven.input.ToolActionRouter;
import com.hexvane.aetherhaven.input.ToolHudKeyRows;
import com.hexvane.aetherhaven.ui.PlayerUiStyle;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;

/**
 * Development spikes for the input action rework (docs/design/INPUT_ACTIONS_AND_TOOL_KEYS.md, S2 to S5).
 *
 * <ul>
 *   <li>{@code trace}: prints every Aetherhaven key press to chat, with Started, Completed and Canceled and timings
 *       (S2 shared keys, S4 tap timing).</li>
 *   <li>{@code window}: the top-left window with a key-cap row for every action, plus a live line listing the
 *       Aetherhaven keys held right now and for how long.</li>
 *   <li>{@code freeze} / {@code unfreeze}: sets walking and jumping to zero, the way placement holds the player still
 *       while the nudge keys move the building.</li>
 *   <li>{@code keydown}: a page that prints whatever a Custom UI KeyDown event sends (S5, key calibration).</li>
 *   <li>{@code clear}: removes the window, stops the readout, unfreezes and turns the trace off.</li>
 * </ul>
 */
final class AetherhavenKeysSpikeCommand extends AbstractPlayerCommand {
    private static final String HUD_KEY = "AetherhavenKeySpike";
    private static final Map<UUID, ScheduledFuture<?>> READOUTS = new ConcurrentHashMap<>();

    private final RequiredArg<String> mode =
        withRequiredArg("mode", "trace, window, freeze, unfreeze, keydown or clear", ArgTypes.STRING);

    AetherhavenKeysSpikeCommand() {
        super("keys", "Input action spikes: trace presses, key window, freeze, KeyDown page");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef playerRef, World world) {
        Player player = store.getComponent(ref, Player.getComponentType());
        if (player == null) {
            return;
        }
        UUID id = playerRef.getUuid();
        switch (ctx.get(mode)) {
            case "trace" -> ctx.sendMessage(Message.raw(ToolActionRouter.toggleTrace(id)
                ? "Key trace on. Press Aetherhaven keys; run it again to stop."
                : "Key trace off."));
            case "window" -> {
                boolean diamond = PlayerUiStyle.available().usesDiamond(playerRef);
                player.getHudManager().removeCustomHud(playerRef, HUD_KEY);
                player.getHudManager().addCustomHud(playerRef, new SpikeHud(playerRef, diamond));
                startReadout(playerRef, world);
                ctx.sendMessage(Message.raw("Key window shown at the top left (" + (diamond ? "Diamond" : "classic") + " style)."));
            }
            case "freeze" -> {
                MovementManager movement = store.getComponent(ref, MovementManager.getComponentType());
                if (movement == null) {
                    return;
                }
                MovementSettings settings = movement.getSettings();
                settings.baseSpeed = 0f;
                settings.jumpForce = 0f;
                settings.horizontalFlySpeed = 0f;
                settings.verticalFlySpeed = 0f;
                movement.update(playerRef.getPacketHandler());
                ctx.sendMessage(Message.raw("Frozen (speed and jump 0). Hold W, A, S, D: the window should list them as held while you stay put. /ah test keys unfreeze to undo."));
            }
            case "unfreeze" -> {
                unfreeze(ref, store);
                ctx.sendMessage(Message.raw("Movement restored."));
            }
            case "keydown" -> player.getPageManager().openCustomPage(ref, store, new KeyDownPage(playerRef));
            case "clear" -> {
                player.getHudManager().removeCustomHud(playerRef, HUD_KEY);
                stopReadout(id);
                unfreeze(ref, store);
                if (ToolActionRouter.toggleTrace(id)) {
                    ToolActionRouter.toggleTrace(id);
                }
                ctx.sendMessage(Message.raw("Key spikes cleared."));
            }
            default -> {
                String m = ctx.get(mode);
                if (m.startsWith("press:")) {
                    press(ctx, ref, store, player, playerRef, world, m);
                } else {
                    ctx.sendMessage(Message.raw("Modes: trace, window, freeze, unfreeze, keydown, clear, press:<action>[:ms]"));
                }
            }
        }
    }

    /**
     * {@code press:Aetherhaven_Nudge_Forward:600} presses an Aetherhaven action and lets go after the given time
     * (default 80 ms), for players with no keyboard such as the headless test player.
     */
    private static void press(CommandContext ctx, Ref<EntityStore> ref, Store<EntityStore> store, Player player, PlayerRef playerRef,
                              World world, String spec) {
        String[] parts = spec.split(":");
        String action = parts.length > 1 ? parts[1] : "";
        if (!AetherhavenInputActions.ALL.contains(action)) {
            ctx.sendMessage(Message.raw("Unknown action. One of: " + String.join(", ", AetherhavenInputActions.ALL)));
            return;
        }
        long holdMs = 80;
        if (parts.length > 2) {
            try {
                holdMs = Math.max(0, Math.min(20_000, Long.parseLong(parts[2])));
            } catch (NumberFormatException e) {
                ctx.sendMessage(Message.raw("The hold time must be milliseconds."));
                return;
            }
        }
        ToolActionRouter.simulate(new ToolActionRouter.Press(action, ToolActionRouter.Phase.STARTED, ref, store, player, playerRef));
        ModScheduler.schedule(() -> world.execute(() -> {
            if (ref.isValid()) {
                ToolActionRouter.simulate(new ToolActionRouter.Press(action, ToolActionRouter.Phase.COMPLETED, ref, store, player, playerRef));
            }
        }), holdMs, TimeUnit.MILLISECONDS);
        ctx.sendMessage(Message.raw("Pressed " + action + " for " + holdMs + " ms."));
    }

    private static void unfreeze(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        MovementManager movement = store.getComponent(ref, MovementManager.getComponentType());
        if (movement != null) {
            movement.resetDefaultsAndUpdate(ref, store);
        }
    }

    private static void startReadout(@Nonnull PlayerRef playerRef, @Nonnull World world) {
        UUID id = playerRef.getUuid();
        stopReadout(id);
        READOUTS.put(id, ModScheduler.scheduleAtFixedRate(() -> world.execute(() -> refresh(playerRef, id)),
            250, 250, TimeUnit.MILLISECONDS));
    }

    private static void stopReadout(@Nonnull UUID id) {
        ScheduledFuture<?> task = READOUTS.remove(id);
        if (task != null) {
            task.cancel(false);
        }
    }

    private static void refresh(@Nonnull PlayerRef playerRef, @Nonnull UUID id) {
        Ref<EntityStore> ref = playerRef.getReference();
        if (ref == null || !ref.isValid()) {
            stopReadout(id);
            return;
        }
        Store<EntityStore> store = ref.getStore();
        Player player = store.getComponent(ref, Player.getComponentType());
        if (player == null || !(player.getHudManager().getCustomHud(HUD_KEY) instanceof SpikeHud hud)) {
            stopReadout(id);
            return;
        }
        TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
        StringBuilder text = new StringBuilder("Held now:");
        boolean any = false;
        for (String action : AetherhavenInputActions.ALL) {
            if (ToolActionRouter.isHeld(id, action)) {
                text.append(any ? ", " : " ").append(action.substring("Aetherhaven_".length()))
                    .append(String.format(" (%.1fs)", ToolActionRouter.heldSeconds(id, action)));
                any = true;
            }
        }
        if (!any) {
            text.append(" nothing");
        }
        if (transform != null) {
            var p = transform.getPosition();
            text.append(String.format("\nPosition: %.2f, %.2f, %.2f", p.x, p.y, p.z));
        }
        UICommandBuilder b = new UICommandBuilder();
        b.set("#KeySpikeStatus.Text", text.toString());
        hud.update(false, b);
    }

    private static final class SpikeHud extends CustomUIHud {
        private final boolean diamond;

        SpikeHud(@Nonnull PlayerRef playerRef, boolean diamond) {
            super(playerRef, HUD_KEY, 0);
            this.diamond = diamond;
        }

        @Override
        protected void build(@Nonnull UICommandBuilder b) {
            b.append("Aetherhaven/KeySpikeHud.ui");
            int i = 0;
            for (String action : AetherhavenInputActions.ALL) {
                String[] parts = action.substring("Aetherhaven_".length()).split("_");
                StringBuilder langKey = new StringBuilder(parts[0].toLowerCase());
                for (int p = 1; p < parts.length; p++) {
                    langKey.append(parts[p]);
                }
                i = ToolHudKeyRows.appendAction(b, "#KeySpikeRows", i, diamond, action,
                    Message.translation("aetherhaven_controls." + langKey + ".name"), Message.raw(action));
            }
        }
    }

    /** Takes the raw event string, so whatever the client sends for KeyDown is printed unparsed. */
    private static final class KeyDownPage extends CustomUIPage {
        KeyDownPage(@Nonnull PlayerRef playerRef) {
            super(playerRef, CustomPageLifetime.CanDismiss);
        }

        @Override
        public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store) {
            b.append("Aetherhaven/KeySpikeKeyDownPage.ui");
            e.addEventBinding(CustomUIEventBindingType.KeyDown, "#KeySpikeField",
                EventData.of("Source", "field").append("@Value", "#KeySpikeField.Value"), false);        }

        @Override
        public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull String raw) {
            playerRef.sendMessage(Message.raw("KeyDown: " + raw));
            UICommandBuilder b = new UICommandBuilder();
            b.set("#KeySpikeLast.Text", "Last event: " + raw);
            sendUpdate(b, false);
        }
    }
}
