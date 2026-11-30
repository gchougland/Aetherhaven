package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Screen S6 (DESIGN 6): the gallery HUD line, a small walnut plaque top centre, inside the interior only. Rotunda and
 * hall: "Museum of X: 57 of 285 on show"; in a room: "The Forge Line: 12 of 31", with the wing's icon and a bar.
 * OWNER: m2-screens. Driven by the awake-only room task (MuseumRoomTask, m2-life) every two seconds.
 */
public final class MuseumHud {
    /** Key of this HUD layer, so no other mod or screen replaces it. */
    public static final String HUD_KEY = "Aetherhaven.MuseumHud";
    static final String DOC = "Aetherhaven/MuseumHud.ui";
    static final String U = MuseumPlacardPage.U;
    /** Players who were shown the line, per town, so the line is taken down when they leave the galleries. */
    private static final Map<UUID, Set<PlayerRef>> SHOWN = new ConcurrentHashMap<>();

    private MuseumHud() {}

    /** The plaque itself. Sends an update only when what it says changes. */
    static final class Plaque extends CustomUIHud {
        @Nullable
        private String last;

        private final boolean diamond;

        Plaque(@Nonnull PlayerRef playerRef, boolean diamond) {
            super(playerRef, HUD_KEY, 0);
            this.diamond = diamond;
        }

        @Override
        protected void build(@Nonnull UICommandBuilder b) {
            b.append(diamond ? "Aetherhaven/MuseumHud_Diamond.ui" : DOC);
            last = null;
        }

        void show(@Nonnull String signature, @Nonnull Message name, boolean room, @Nonnull String icon, int shown, int total) {
            if (signature.equals(last)) {
                return;
            }
            last = signature;
            UICommandBuilder b = new UICommandBuilder();
            if (diamond) {
                b.set("#MuseumHudText.TextSpans", name);
                b.set("#MuseumHudCount.Text", shown + " / " + total);
            } else {
                b.set("#MuseumHudText.TextSpans", Message.translation(U + (room ? "hud.room" : "hud.museum"))
                    .param(room ? "room" : "museum", name)
                    .param("shown", Integer.toString(shown)).param("total", Integer.toString(total)));
            }
            b.set("#MuseumHudIcon.ItemId", icon);
            b.set("#MuseumHudBar.Value", MuseumLedgerRules.fraction(shown, total));
            update(false, b);
        }
    }

    /** The room task's listener: sets each player's line from the room they stand in, and clears it when they leave. */
    public static final class RoomLine implements MuseumRoomTask.Listener {
        @Override
        public void tick(@Nonnull World interior, @Nonnull UUID townId) {
            // The record lives on the home world's thread; this only reads it with map gets (no iteration), so a
            // placing recorded meanwhile shows at worst one tick late.
            TownRecord town = MuseumScreenUse.town(townId);
            if (town == null || !MuseumService.available()) {
                return;
            }
            TownMuseum museum = town.peekMuseum();
            MuseumCatalog catalog = MuseumCatalog.current();
            MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
            Set<PlayerRef> here = new HashSet<>();
            for (PlayerRef playerRef : interior.getPlayerRefs()) {
                Ref<EntityStore> ref = playerRef.getReference();
                if (ref == null || !ref.isValid()) {
                    continue;
                }
                Store<EntityStore> store = ref.getStore();
                Player player = store.getComponent(ref, Player.getComponentType());
                TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
                if (player == null || transform == null) {
                    continue;
                }
                here.add(playerRef);
                Vector3d at = transform.getPosition();
                MuseumPlanGenerator.Room room = plan.roomAt((int) Math.floor(at.x()), (int) Math.floor(at.y()), (int) Math.floor(at.z()));
                Plaque plaque = plaque(player, playerRef);
                if (room != null) {
                    int[] count = MuseumScreenUse.roomCount(plan, museum, room.id());
                    plaque.show("room:" + room.id() + ":" + count[0] + ":" + count[1],
                        MuseumScreenUse.roomName(room), true, MuseumDirectoryPage.icon(catalog.wing(room.wingId()), plan, room),
                        count[0], count[1]);
                } else {
                    int shown = MuseumPolicy.donatedTotal(museum, catalog.wings());
                    int total = catalog.totalExhibits();
                    plaque.show("museum:" + town.getDisplayName() + ":" + shown + ":" + total,
                        Message.translation(U + "hud.museumName").param("town", town.getDisplayName()), false,
                        MuseumDirectoryPage.FALLBACK_ICON, shown, total);
                }
            }
            Set<PlayerRef> before = SHOWN.put(townId, here);
            if (before != null) {
                for (PlayerRef gone : before) {
                    if (!here.contains(gone)) {
                        takeDown(gone);
                    }
                }
            }
        }

        @Override
        public void asleep(@Nonnull UUID townId) {
            Set<PlayerRef> before = SHOWN.remove(townId);
            if (before != null) {
                before.forEach(MuseumHud::takeDown);
            }
        }
    }

    @Nonnull
    private static Plaque plaque(@Nonnull Player player, @Nonnull PlayerRef playerRef) {
        var styles = com.hexvane.aetherhaven.ui.PlayerUiStyle.available();
        boolean diamond = styles != null && styles.usesDiamond(playerRef);
        if (player.getHudManager().getCustomHud(HUD_KEY) instanceof Plaque plaque) {
            if (plaque.diamond == diamond) {
                return plaque;
            }
            player.getHudManager().removeCustomHud(playerRef, HUD_KEY);
        }
        Plaque created = new Plaque(playerRef, diamond);
        player.getHudManager().addCustomHud(playerRef, created);
        return created;
    }

    /** Removes the line on the thread of whatever world the player is in now. */
    private static void takeDown(@Nonnull PlayerRef playerRef) {
        Ref<EntityStore> ref = playerRef.getReference();
        if (ref == null || !ref.isValid()) {
            return;
        }
        World world = ref.getStore().getExternalData().getWorld();
        world.execute(() -> {
            if (!ref.isValid()) {
                return;
            }
            Player player = ref.getStore().getComponent(ref, Player.getComponentType());
            if (player != null && player.getHudManager().getCustomHud(HUD_KEY) instanceof Plaque) {
                player.getHudManager().removeCustomHud(playerRef, HUD_KEY);
            }
        });
    }

    /** Called once from MuseumBootstrap.register. The listener itself is added by the Bootstrap. */
    static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {}
}
