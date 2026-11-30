package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import java.util.concurrent.TimeUnit;
import com.hypixel.hytale.server.core.universe.Universe;
import java.util.concurrent.CompletableFuture;
import com.hexvane.aetherhaven.ui.AetherhavenInteractiveCustomUIPage;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hexvane.aetherhaven.ui.PlayerUiStyle;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Screen S4 (DESIGN 6): the Directory, a floor plan drawn from the generated plan itself: a row per hall bay with its
 * west and east rooms, each filled by its fraction on show, pack rooms marked with their pack; the rotunda at the
 * foot. Click a room, then Go to room (P15: travel lands on a free floor cell or not at all).
 * OWNER: m2-screens. Callers: MuseumScreenUse.directory (the Directory Stand block).
 */
public final class MuseumDirectoryPage extends AetherhavenInteractiveCustomUIPage<MuseumDirectoryPage.Data> {
    static final String U = MuseumPlacardPage.U;
    static final String DOC = "Aetherhaven/MuseumDirectory.ui";
    static final String BAY_DOC = "Aetherhaven/MuseumDirectoryBay.ui";
    /** Icon of a room whose wing and pieces have no item on this server: the Directory Stand itself. */
    static final String FALLBACK_ICON = "Aetherhaven_Museum_Directory_Stand";

    private final UUID townId;
    private final boolean diamond;
    @Nullable
    private String selected;

    private MuseumDirectoryPage(@Nonnull PlayerRef player, @Nonnull UUID townId) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.townId = townId;
        var styles = PlayerUiStyle.available();
        this.diamond = styles != null && styles.usesDiamond(player);
    }

    /** World thread of the interior, never inside an interaction tick. Returns false when nothing was opened. */
    public static boolean open(@Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store, @Nonnull PlayerRef playerRef, @Nonnull UUID townId) {
        if (!player.isValid() || !MuseumService.available() || MuseumScreenUse.town(townId) == null) {
            return false;
        }
        Player component = store.getComponent(player, Player.getComponentType());
        if (component == null) {
            return false;
        }
        component.getPageManager().openCustomPage(player, store, new MuseumDirectoryPage(playerRef, townId));
        return true;
    }

    /** Called once from MuseumBootstrap.register: adds {@code /ah test museumscreens}. */
    static void register(@Nonnull AetherhavenPlugin core) {
        AetherhavenTestCommand.addFeatureCheck(new ScreensCheck());
        AetherhavenTestCommand.addFeatureCheck(new PlayerCheck("museumscreendir", "directory"));
        AetherhavenTestCommand.addFeatureCheck(new PlayerCheck("museumscreentravel", "travel"));
        AetherhavenTestCommand.addFeatureCheck(new PlayerCheck("museumscreenprep", "prep"));
        AetherhavenTestCommand.addFeatureCheck(new PlayerCheck("museumscreenhud", "hud"));
    }

    /**
     * Player-run twins of the screens (m2-screens), for the headless player inside its town's galleries:
     * {@code museumscreendir} runs the very handler the Directory Stand's Use runs; {@code museumscreentravel} sends the
     * player to a floor cell three blocks from the arrival through the same teleport travel uses, and reads its
     * position back a second later; {@code museumscreenprep} opens the Prep report with a sample report;
     * {@code museumscreenhud} runs one tick of the HUD line.
     */
    static final class PlayerCheck extends AbstractPlayerCommand {
        private final String mode;

        PlayerCheck(@Nonnull String name, @Nonnull String mode) {
            super(name, "Walk-in Museum screens: " + mode + " for the player running it (m2-screens)");
            setPermissionGroups("hytale:WorldEditor");
            this.mode = mode;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            String line = ScreensCheck.LINE + mode + " ";
            UUID townId = MuseumLedgerRules.townIdFromWorldName(world.getName());
            if (townId == null) {
                ctx.sendMessage(Message.raw(line + "FAIL not inside a museum interior"));
                return;
            }
            switch (mode) {
                case "directory" -> {
                    MuseumScreenUse.directory(world, ref);
                    ctx.sendMessage(Message.raw(line + "ran the Directory Stand handler"));
                }
                case "travel" -> {
                    MuseumLedgerRules.SolidAt real = (x, y, z) -> MuseumScreenUse.solidAt(world, x, y, z);
                    int[] arrival = MuseumInteriorLayout.current().arrival();
                    int[] spot = MuseumLedgerRules.landing(new int[] {arrival[0] + 3, arrival[1], arrival[2]}, real);
                    if (spot == null) {
                        ctx.sendMessage(Message.raw(line + "FAIL no floor three blocks from the arrival"));
                        return;
                    }
                    MuseumScreenUse.walkTo(world, ref, spot);
                    com.hexvane.aetherhaven.ModScheduler.schedule(() -> world.execute(() -> {
                        TransformComponent transform = ref.isValid() ? store.getComponent(ref, TransformComponent.getComponentType()) : null;
                        if (transform == null) {
                            ctx.sendMessage(Message.raw(line + "FAIL the player is gone"));
                            return;
                        }
                        var at = transform.getPosition();
                        int bx = (int) Math.floor(at.x());
                        int by = (int) Math.floor(at.y());
                        int bz = (int) Math.floor(at.z());
                        boolean floor = real.at(bx, by - 1, bz) == 1 && real.at(bx, by, bz) == 0 && real.at(bx, by + 1, bz) == 0;
                        boolean there = bx == spot[0] && bz == spot[2] && Math.abs(by - spot[1]) <= 1;
                        ctx.sendMessage(Message.raw(line + (floor && there ? "PASS" : "FAIL") + " sent to " + spot[0] + "," + spot[1] + "," + spot[2]
                            + ", stands at " + String.format(java.util.Locale.ROOT, "%.2f,%.2f,%.2f", at.x(), at.y(), at.z())
                            + (floor ? " on a free floor cell" : " NOT on a free floor cell")));
                    }), 1500, TimeUnit.MILLISECONDS);
                }
                case "prep" -> {
                    String roomId = MuseumPlanGenerator.current().rooms().isEmpty() ? "core_forge_line" : MuseumPlanGenerator.current().rooms().getFirst().id();
                    MuseumPrepReportPage.Report report = new MuseumPrepReportPage.Report(
                        List.of(new MuseumPrepReportPage.Placed(roomId, "armoury", "Armor_Iron_Head", null),
                            new MuseumPrepReportPage.Placed(roomId, "armoury", "Armor_Iron_Chest", "iron"),
                            new MuseumPrepReportPage.Placed("", "flora", "Plant_Flower_Common_Red", null)),
                        List.of(new MuseumPrepReportPage.Refused("Weapon_Sword_Iron", MuseumService.LANG + "display.busy")));
                    boolean opened = MuseumPrepReportPage.open(ref, store, player, townId, report);
                    ctx.sendMessage(Message.raw(line + (opened ? "opened the sample report" : "FAIL did not open")));
                }
                case "hud" -> {
                    new MuseumHud.RoomLine().tick(world, townId);
                    ctx.sendMessage(Message.raw(line + "ran one tick of the HUD line"));
                }
                default -> ctx.sendMessage(Message.raw(line + "FAIL unknown mode"));
            }
        }
    }

    /**
     * {@code /ah test museumscreens} (m2-screens): in a museum interior that is loaded (run {@code ah test museumslice}
     * first), the travel rule of P15 is run against the REAL pasted blocks: the arrival cell is a free floor cell; a
     * target sunk into the floor is lifted onto it; a target in the void, or with nothing loaded, gives no landing.
     * Then every room of the generated plan is asked for its travel cell and each must land (none while the plan is
     * empty, which is said in the line).
     */
    static final class ScreensCheck extends AbstractAsyncCommand {
        static final String LINE = "Museum screens check: ";

        ScreensCheck() {
            super("museumscreens", "Walk-in Museum: travel from the Directory and Ledger lands on a floor cell (proof P15)");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
            World interior = null;
            for (World world : Universe.get().getWorlds().values()) {
                if (MuseumLedgerRules.townIdFromWorldName(world.getName()) != null) {
                    interior = world;
                    break;
                }
            }
            if (interior == null) {
                ctx.sendMessage(Message.raw(LINE + "FAIL no museum interior is loaded (run ah test museumslice first)"));
                return CompletableFuture.completedFuture(null);
            }
            World inside = interior;
            CompletableFuture<Void> done = new CompletableFuture<>();
            inside.execute(() -> {
                try {
                    ctx.sendMessage(Message.raw(LINE + run(inside)));
                } catch (RuntimeException failure) {
                    ctx.sendMessage(Message.raw(LINE + "FAIL " + failure));
                }
                done.complete(null);
            });
            return done;
        }

        @Nonnull
        private static String run(@Nonnull World inside) {
            MuseumLedgerRules.SolidAt real = (x, y, z) -> MuseumScreenUse.solidAt(inside, x, y, z);
            int[] arrival = MuseumInteriorLayout.current().arrival();
            int[] floor = MuseumLedgerRules.landing(arrival, real);
            if (floor == null) {
                return "FAIL the arrival cell " + cell(arrival) + " has no free floor near it";
            }
            String standing = "below=" + real.at(floor[0], floor[1] - 1, floor[2]) + " feet=" + real.at(floor[0], floor[1], floor[2])
                + " head=" + real.at(floor[0], floor[1] + 1, floor[2]);
            int[] sunk = MuseumLedgerRules.landing(new int[] {floor[0], floor[1] - 1, floor[2]}, real);
            int[] voidCell = MuseumLedgerRules.landing(new int[] {floor[0], floor[1] + 40, floor[2]}, real);
            int[] farCell = MuseumLedgerRules.landing(new int[] {floor[0] + 4000, floor[1], floor[2] + 4000}, real);
            if (sunk == null || sunk[1] != floor[1]) {
                return "FAIL a target sunk into the floor at " + cell(floor) + " was not lifted onto it: " + cell(sunk);
            }
            if (voidCell != null || farCell != null) {
                return "FAIL a target in the void landed: " + cell(voidCell) + " " + cell(farCell);
            }
            MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
            int landed = 0;
            List<String> missed = new ArrayList<>();
            for (MuseumPlanGenerator.Room room : plan.rooms()) {
                if (MuseumLedgerRules.landing(plan.travelCell(room.id()), real) != null) {
                    landed++;
                } else {
                    missed.add(room.id());
                }
            }
            if (!missed.isEmpty()) {
                return "FAIL rooms with no floor at their travel cell: " + missed;
            }
            return "PASS in " + inside.getName() + ": arrival " + cell(arrival) + " lands on " + cell(floor) + " (" + standing + "), sunk target lifted to "
                + cell(sunk) + ", void and unloaded targets give no landing; plan rooms " + plan.rooms().size() + ", landed " + landed
                + (plan.isEmpty() ? " (the plan is empty until m2-plan publishes one)" : "");
        }

        @Nonnull
        private static String cell(@Nullable int[] cell) {
            return cell == null ? "none" : cell[0] + "," + cell[1] + "," + cell[2];
        }
    }

    /** One row of the plan: the hall bay and the rooms west and east of it. */
    record Bay(@Nonnull String arm, int bay, @Nullable MuseumPlanGenerator.Room west, @Nullable MuseumPlanGenerator.Room east, int order) {}

    /**
     * The plan's rooms as bays, the bay walked first LAST (the list is drawn from the far end down to the rotunda).
     * A bay that holds two rooms on one side keeps the second in a bay of its own.
     */
    @Nonnull
    static List<Bay> bays(@Nonnull List<MuseumPlanGenerator.Room> rooms) {
        Map<String, Bay> byKey = new LinkedHashMap<>();
        List<Bay> extra = new ArrayList<>();
        for (MuseumPlanGenerator.Room room : rooms) {
            String key = room.arm() + ":" + room.bay();
            Bay bay = byKey.get(key);
            if (bay == null) {
                byKey.put(key, new Bay(room.arm(), room.bay(), room.west() ? room : null, room.west() ? null : room, room.order()));
            } else if (room.west() && bay.west() == null) {
                byKey.put(key, new Bay(bay.arm(), bay.bay(), room, bay.east(), Math.min(bay.order(), room.order())));
            } else if (!room.west() && bay.east() == null) {
                byKey.put(key, new Bay(bay.arm(), bay.bay(), bay.west(), room, Math.min(bay.order(), room.order())));
            } else {
                extra.add(new Bay(room.arm(), room.bay(), room.west() ? room : null, room.west() ? null : room, room.order()));
            }
        }
        List<Bay> out = new ArrayList<>(byKey.values());
        out.addAll(extra);
        out.sort(Comparator.comparingInt(Bay::order).reversed());
        return out;
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store) {
        b.append(diamond ? "Aetherhaven/MuseumDirectory_Diamond.ui" : DOC);
        if (!fill(b, e, store)) {
            close();
        }
    }

    private boolean fill(@Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store) {
        TownRecord town = MuseumScreenUse.town(townId);
        if (town == null) {
            return false;
        }
        TownMuseum museum = town.peekMuseum();
        MuseumCatalog catalog = MuseumCatalog.current();
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        List<MuseumPlanGenerator.Room> rooms = plan.rooms();
        if (selected == null || plan.room(selected) == null) {
            selected = rooms.isEmpty() ? null : rooms.getFirst().id();
        }
        b.set("#DirTitle.TextSpans", Message.translation(U + "directory.title"));
        b.set("#DirRotundaName.TextSpans", Message.translation(U + "directory.rotunda"));
        b.set("#DirRotundaNote.TextSpans", Message.translation(U + "directory.rotundaNote"));
        b.set("#DirDetailHead.TextSpans", Message.translation(U + "directory.head"));
        b.set("#DirGoText.TextSpans", Message.translation(U + "directory.go"));
        Message museumName = Message.translation(U + "hud.museumName").param("town", town.getDisplayName());
        if (diamond) b.set("#DirMuseumName.TextSpans", museumName);
        b.set("#DirSummary.TextSpans", rooms.isEmpty() ? Message.translation(U + "directory.empty")
            : Message.translation(U + "directory.summary").param("museum", museumName)
                .param("shown", Integer.toString(MuseumPolicy.donatedTotal(museum, catalog.wings())))
                .param("total", Integer.toString(catalog.totalExhibits())).param("rooms", Integer.toString(rooms.size())));
        b.clear("#DirBays");
        List<Bay> bays = bays(rooms);
        for (int index = 0; index < bays.size(); index++) {
            Bay bay = bays.get(index);
            String row = "#DirBays[" + index + "]";
            b.append("#DirBays", diamond ? "Aetherhaven/MuseumDirectoryBay_Diamond.ui" : BAY_DOC);
            String arm = bay.arm();
            b.set(row + " #BayHallLabel.TextSpans", Message.translation(U + "directory.arm."
                + ("life".equals(arm) || "arms".equals(arm) || "town".equals(arm) ? arm : "hall")));
            side(b, e, row, "West", bay.west(), plan, museum, catalog);
            side(b, e, row, "East", bay.east(), plan, museum, catalog);
        }
        MuseumPlanGenerator.Room room = selected == null ? null : plan.room(selected);
        boolean inside = townId.equals(MuseumLedgerRules.townIdFromWorldName(store.getExternalData().getWorld().getName()));
        b.set("#DirGo.Visible", room != null && inside);
        if (room == null) {
            b.set("#DirDetailName.TextSpans", Message.translation(U + "directory.pick"));
            b.set("#DirDetailWing.Text", "");
            b.set("#DirDetailCount.Text", "");
            b.set("#DirDetailBar.Value", 0f);
            b.set("#DirDetailPack.Text", "");
            b.set("#DirDetailNote.Text", "");
            return true;
        }
        MuseumWing wing = catalog.wing(room.wingId());
        int[] count = MuseumScreenUse.roomCount(plan, museum, room.id());
        b.set("#DirDetailIcon.ItemId", icon(wing, plan, room));
        b.set("#DirDetailName.TextSpans", MuseumScreenUse.roomName(room));
        b.set("#DirDetailWing.TextSpans", wing == null || wing.nameLangKey().isEmpty() ? Message.raw(room.wingId()) : Message.translation(wing.nameLangKey()));
        b.set("#DirDetailCount.TextSpans", Message.translation(U + "directory.count")
            .param("shown", Integer.toString(count[0])).param("total", Integer.toString(count[1])));
        b.set("#DirDetailBar.Value", MuseumLedgerRules.fraction(count[0], count[1]));
        b.set("#DirDetailPack.TextSpans", room.pack() == null ? Message.translation(U + "directory.core")
            : Message.translation(U + "directory.pack").param("pack", room.pack()));
        b.set("#DirDetailNote.TextSpans", Message.translation(U + (inside ? "directory.arrive" : "directory.outside")));
        if (inside) {
            e.addEventBinding(CustomUIEventBindingType.Activating, "#DirGo", EventData.of("Action", "Go").append("Key", room.id()), false);
        }
        return true;
    }

    private void side(
        @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull String row, @Nonnull String side, @Nullable MuseumPlanGenerator.Room room,
        @Nonnull MuseumPlanGenerator.Plan plan, @Nullable TownMuseum museum, @Nonnull MuseumCatalog catalog
    ) {
        String p = row + " #Bay" + side;
        b.set(p + ".Visible", room != null);
        if (room == null) {
            return;
        }
        int[] count = MuseumScreenUse.roomCount(plan, museum, room.id());
        b.set(p + "Icon.ItemId", icon(catalog.wing(room.wingId()), plan, room));
        b.set(p + "Name.TextSpans", MuseumScreenUse.roomName(room));
        b.set(p + "Count.TextSpans", room.pack() == null
            ? Message.translation(U + "directory.count").param("shown", Integer.toString(count[0])).param("total", Integer.toString(count[1]))
            : Message.translation(U + "directory.pack").param("pack", room.pack()));
        b.set(p + "Bar.Value", MuseumLedgerRules.fraction(count[0], count[1]));
        b.set(p + "Chosen.Visible", room.id().equals(selected));
        if (diamond) {
            b.set(p + "ChosenBar.Visible", room.id().equals(selected));
            b.set(p + "ChosenBar.Value", MuseumLedgerRules.fraction(count[0], count[1]));
        }
        b.set(p + ".TooltipTextSpans", Message.translation(U + "directory.count")
            .param("shown", Integer.toString(count[0])).param("total", Integer.toString(count[1])));
        e.addEventBinding(CustomUIEventBindingType.Activating, p, EventData.of("Action", "Pick").append("Key", room.id()), false);
    }

    /** The wing's icon; else the first piece placed in the room; else the room's first place. Never an unknown item. */
    @Nonnull
    static String icon(@Nullable MuseumWing wing, @Nonnull MuseumPlanGenerator.Plan plan, @Nonnull MuseumPlanGenerator.Room room) {
        if (wing != null && !wing.iconItemId().isEmpty() && Item.getAssetMap().getAsset(wing.iconItemId()) != null) {
            return wing.iconItemId();
        }
        for (MuseumSeat seat : plan.seats()) {
            if (seat.roomId().equals(room.id()) && seat.itemId() != null && Item.getAssetMap().getAsset(seat.itemId()) != null) {
                return seat.itemId();
            }
        }
        return FALLBACK_ICON;
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        if (data.action == null) {
            close();
            return;
        }
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        switch (data.action) {
            case "Pick" -> {
                if (data.key != null && plan.room(data.key) != null) {
                    selected = data.key;
                }
            }
            case "Go" -> {
                World world = store.getExternalData().getWorld();
                if (data.key != null && MuseumScreenUse.travel(world, ref, playerRef, townId, data.key)) {
                    close();
                    return;
                }
            }
            default -> {}
        }
        UICommandBuilder b = new UICommandBuilder();
        UIEventBuilder e = new UIEventBuilder();
        if (fill(b, e, store)) {
            sendUpdate(b, e, false);
        } else {
            close();
        }
    }

    public static final class Data {
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
            .append(new KeyedCodec<>("Key", Codec.STRING), (d, v) -> d.key = v, d -> d.key).add().build();
        String action;
        String key;
    }
}
