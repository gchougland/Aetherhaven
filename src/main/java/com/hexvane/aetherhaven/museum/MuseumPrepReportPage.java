package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.ui.AetherhavenInteractiveCustomUIPage;
import com.hexvane.aetherhaven.ui.UiMaterialLabels;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Screen S5 (DESIGN 6): the Prep Desk's report, "14 pieces placed" grouped by room with each piece's icon, a wax seal
 * on the piece that finished a set, what was left in the pack and why, and "Take me there" per room.
 * OWNER: m2-screens. Callers: m2-mounts (MuseumDonations.useCrate, after the Prep Desk took something).
 */
public final class MuseumPrepReportPage extends AetherhavenInteractiveCustomUIPage<MuseumPrepReportPage.Data> {
    static final String U = MuseumPlacardPage.U;
    private final boolean diamond;

    private String document(String part) {
        return "Aetherhaven/MuseumPrep" + part + (diamond ? "_Diamond.ui" : ".ui");
    }


    /** One piece the desk placed. {@code setCompleted} is the set id this piece finished, or null. */
    public record Placed(@Nonnull String roomId, @Nonnull String wingId, @Nonnull String itemId, @Nullable String setCompleted) {}

    /** One carried piece the desk did not take, and why (a language key of the refusal line). */
    public record Refused(@Nonnull String itemId, @Nonnull String reasonLangKey) {}

    /** What one Use of the Prep Desk did. */
    public record Report(@Nonnull List<Placed> placed, @Nonnull List<Refused> refused) {
        public Report {
            placed = List.copyOf(placed);
            refused = List.copyOf(refused);
        }
    }

    private final UUID townId;
    private final Report report;

    private MuseumPrepReportPage(@Nonnull PlayerRef player, @Nonnull UUID townId, @Nonnull Report report) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        var styles = com.hexvane.aetherhaven.ui.PlayerUiStyle.available();
        diamond = styles != null && styles.usesDiamond(player);
        this.townId = townId;
        this.report = report;
    }

    /** World thread of the interior, never inside an interaction tick. Returns false when nothing was opened. */
    public static boolean open(
        @Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store, @Nonnull PlayerRef playerRef, @Nonnull UUID townId, @Nonnull Report report
    ) {
        if (!player.isValid() || !MuseumService.available() || (report.placed().isEmpty() && report.refused().isEmpty())) {
            return false;
        }
        Player component = store.getComponent(player, Player.getComponentType());
        if (component == null) {
            return false;
        }
        component.getPageManager().openCustomPage(player, store, new MuseumPrepReportPage(playerRef, townId, report));
        return true;
    }

    /** Called once from MuseumBootstrap.register. Nothing to register: m2-mounts opens it after the desk's work. */
    static void register(@Nonnull AetherhavenPlugin core) {}

    /**
     * The placed pieces by room, in the order the rooms first appear in the report. A piece whose room the plan does
     * not know (no seat: the room id is empty, or the plan changed) is grouped by its wing instead, so pieces of two
     * wings never share one card under one wing's name (review).
     */
    @Nonnull
    static Map<String, List<Placed>> byRoom(@Nonnull List<Placed> placed, @Nonnull java.util.function.Predicate<String> knownRoom) {
        Map<String, List<Placed>> out = new LinkedHashMap<>();
        for (Placed piece : placed) {
            String key = knownRoom.test(piece.roomId()) ? piece.roomId() : "wing:" + piece.wingId();
            out.computeIfAbsent(key, id -> new ArrayList<>()).add(piece);
        }
        return out;
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store) {
        b.append(document("Report"));
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        MuseumCatalog catalog = MuseumCatalog.current();
        boolean inside = townId.equals(MuseumLedgerRules.townIdFromWorldName(store.getExternalData().getWorld().getName()));
        int count = report.placed().size();
        b.set("#PrepTitle.TextSpans", Message.translation(U + "prep.title"));
        b.set("#PrepSummary.TextSpans", count == 0 ? Message.translation(U + "prep.none")
            : count == 1 ? Message.translation(U + "prep.summaryOne")
            : Message.translation(U + "prep.summary").param("count", Integer.toString(count)));
        b.set("#PrepLine.TextSpans", count == 0 ? Message.raw("") : Message.translation(U + "prep.line"));
        b.set("#PrepCloseText.TextSpans", Message.translation(U + "close"));
        e.addEventBinding(CustomUIEventBindingType.Activating, "#PrepClose", EventData.of("Action", "Close"), false);
        int roomIndex = 0;
        for (Map.Entry<String, List<Placed>> entry : byRoom(report.placed(), id -> !id.isEmpty() && plan.room(id) != null).entrySet()) {
            List<Placed> pieces = entry.getValue();
            String roomId = pieces.getFirst().roomId();
            MuseumPlanGenerator.Room room = roomId.isEmpty() ? null : plan.room(roomId);
            String card = "#PrepRooms[" + roomIndex + "]";
            b.append("#PrepRooms", document("Room"));
            b.set(card + " #PrepRoomName.TextSpans", room == null ? wingName(catalog.wing(pieces.getFirst().wingId()), pieces.getFirst().wingId()) : MuseumScreenUse.roomName(room));
            b.set(card + " #PrepRoomCount.TextSpans", Message.translation(U + "prep.roomCount").param("count", Integer.toString(pieces.size())));
            boolean go = inside && room != null;
            b.set(card + " #PrepRoomGo.Visible", go);
            if (go) {
                b.set(card + " #PrepRoomGoText.TextSpans", Message.translation(U + "prep.go"));
                e.addEventBinding(CustomUIEventBindingType.Activating, card + " #PrepRoomGo", EventData.of("Action", "Go").append("Key", roomId), false);
            }
            List<String> sets = new ArrayList<>();
            for (int index = 0; index < pieces.size(); index++) {
                Placed piece = pieces.get(index);
                String cell = card + " #PrepRoomPieces[" + index + "]";
                b.append(card + " #PrepRoomPieces", document("Piece"));
                b.set(cell + " #PieceIcon.ItemId", piece.itemId());
                b.set(cell + " #PieceSeal.Visible", piece.setCompleted() != null);
                if (piece.setCompleted() != null) {
                    MuseumWing wing = catalog.wing(piece.wingId());
                    MuseumWing.ExhibitSet set = wing == null ? null : wing.set(piece.setCompleted());
                    sets.add(set == null || set.nameLangKey() == null ? piece.setCompleted() : "{" + set.nameLangKey() + "}");
                }
            }
            b.set(card + " #PrepRoomSets.Visible", !sets.isEmpty());
            if (!sets.isEmpty()) {
                b.set(card + " #PrepRoomSets.TextSpans", Message.translation(U + "prep.sets").param("sets", setNames(sets)));
            }
            roomIndex++;
        }
        b.set("#PrepRefusedHead.Visible", !report.refused().isEmpty());
        b.set("#PrepRefusedHead.TextSpans", Message.translation(U + "prep.refusedHead"));
        for (int index = 0; index < report.refused().size(); index++) {
            Refused refused = report.refused().get(index);
            String row = "#PrepRefused[" + index + "]";
            b.append("#PrepRefused", document("Refused"));
            b.set(row + " #RefusedIcon.ItemId", refused.itemId());
            b.set(row + " #RefusedName.TextSpans", UiMaterialLabels.itemNameMessage(refused.itemId()));
            // m2-mounts' reasons name the piece ({item}, e.g. aetherhaven_museum.display.busy); a reason without it ignores the param.
            b.set(row + " #RefusedWhy.TextSpans", Message.translation(refused.reasonLangKey()).param("item", UiMaterialLabels.itemNameMessage(refused.itemId())));
        }
    }

    /**
     * The heading of a piece whose room is not in the plan (no seat, or a plan that changed): its wing's name, never a
     * raw room id (review).
     */
    @Nonnull
    private static Message wingName(@Nullable MuseumWing wing, @Nonnull String wingId) {
        return wing == null || wing.nameLangKey().isEmpty() ? Message.raw(wingId) : Message.translation(wing.nameLangKey());
    }

    /** Set names joined with commas; a name written as {key} is translated. */
    @Nonnull
    private static Message setNames(@Nonnull List<String> sets) {
        Message out = Message.raw("");
        for (int index = 0; index < sets.size(); index++) {
            String name = sets.get(index);
            if (index > 0) {
                out = out.insert(Message.raw(", "));
            }
            out = out.insert(name.startsWith("{") && name.endsWith("}") ? Message.translation(name.substring(1, name.length() - 1)) : Message.raw(name));
        }
        return out;
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        if ("Go".equals(data.action) && data.key != null) {
            World world = store.getExternalData().getWorld();
            if (MuseumScreenUse.travel(world, ref, playerRef, townId, data.key)) {
                close();
            }
            return;
        }
        close();
    }

    public static final class Data {
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
            .append(new KeyedCodec<>("Key", Codec.STRING), (d, v) -> d.key = v, d -> d.key).add().build();
        String action;
        String key;
    }
}
