package com.hexvane.aetherhaven.landmark.homestead;

import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import com.hexvane.aetherhaven.landmark.Landmarks;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.ui.DialoguePage;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/**
 * {@code /ah homestead list|talk}: admin view of the found houses. {@code talk} opens the nearest homesteader's own
 * dialogue page for the player, exactly as pressing the use key on them does; it is how a headless test player, which
 * cannot press use on an NPC, walks the favour and the invitation through the real dialogue.
 */
public final class HomesteadCommand extends AbstractCommandCollection {
    private static final String HELP = "aetherhaven_commands_help.commands.aetherhaven.homestead.";

    public HomesteadCommand() {
        super("homestead", HELP + "desc");
        this.setPermissionGroups("hytale:WorldEditor");
        this.addSubCommand(new ListSub());
        this.addSubCommand(new TalkSub());
    }

    private static final class ListSub extends AbstractPlayerCommand {
        ListSub() {
            super("list", HELP + "list.desc");
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            if (!LandmarksFeature.enabled()) {
                ctx.sendMessage(Message.translation("aetherhaven_landmarks.cmd.off"));
                return;
            }
            int n = 0;
            for (LandmarkRecord r : LandmarkRegistry.all(world)) {
                LandmarkType type = Landmarks.typeOf(r);
                if (!HomesteadService.isHomestead(type)) {
                    continue;
                }
                n++;
                JsonObject h = r.homestead();
                Vector3d stand = HomesteadService.standPoint(r, type);
                ctx.sendMessage(Message.raw(String.format("%s %s at %d %d %d (turn %d), stand %.0f %.0f %.0f: %s %s, favour %s, entity %s",
                    r.id().toString().substring(0, 8), r.type(), r.originX(), r.originY(), r.originZ(), r.rotation() * 90,
                    stand.x, stand.y, stand.z, HomesteadRules.state(h), HomesteadRules.character(h),
                    HomesteadRules.favourDone(h) ? "done" : "not done", HomesteadRules.entity(h))));
            }
            if (n == 0) {
                ctx.sendMessage(Message.raw("No homestead is known in this world yet."));
            }
        }
    }

    private static final class TalkSub extends AbstractPlayerCommand {
        TalkSub() {
            super("talk", HELP + "talk.desc");
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            TransformComponent me = store.getComponent(ref, TransformComponent.getComponentType());
            Player player = store.getComponent(ref, Player.getComponentType());
            if (plugin == null || me == null || player == null) {
                return;
            }
            Ref<EntityStore> nearest = null;
            double best = 16.0 * 16.0;
            for (LandmarkRecord r : LandmarkRegistry.all(world)) {
                UUID id = HomesteadRules.entity(r.homestead());
                Ref<EntityStore> npc = id == null || !HomesteadRules.waiting(r.homestead()) ? null : store.getExternalData().getRefFromUUID(id);
                TransformComponent t = npc == null || !npc.isValid() ? null : store.getComponent(npc, TransformComponent.getComponentType());
                if (t != null && t.getPosition().distanceSquared(me.getPosition()) < best) {
                    best = t.getPosition().distanceSquared(me.getPosition());
                    nearest = npc;
                }
            }
            if (nearest == null) {
                ctx.sendMessage(Message.raw("No homesteader stands within 16 blocks."));
                return;
            }
            var tree = plugin.getDialogueCatalog().get(HomesteadService.DIALOGUE_ID);
            if (tree == null) {
                ctx.sendMessage(Message.raw("The homesteader dialogue is not loaded."));
                return;
            }
            player.getPageManager().openCustomPage(ref, store, new DialoguePage(playerRef, plugin.getDialogueCatalog(),
                plugin.createDialogueWorldView(world, nearest), HomesteadService.DIALOGUE_ID, tree.entryOrDefault(), nearest));
        }
    }
}
