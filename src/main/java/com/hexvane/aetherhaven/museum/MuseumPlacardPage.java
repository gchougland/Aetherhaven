package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.hud.AetherhavenCalendar;
import com.hexvane.aetherhaven.town.TownRecord;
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
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Screens S1 and S2 (DESIGN 6): the Placard of a mount or a set, and the Habitat Placard. A small framed card: one row
 * per place with the piece's icon, donor and day, or a darkened icon with "Not yet found" and the hint; the set's
 * tally and reward. Nothing is ever placed from it; a member may take a piece back (MuseumTakeBack).
 * OWNER: m2-screens. Callers: m2-mounts (MuseumDonations, on a Use with an empty hand or an item that does not fit).
 */
public final class MuseumPlacardPage extends AetherhavenInteractiveCustomUIPage<MuseumPlacardPage.Data> {
    static final String U = "aetherhaven_museum_ui.";
    /** This wave's own new lines (m2-fix-letters). */
    static final String L = "aetherhaven_museum_letters.";
    private final boolean diamond;

    private String document(String part) {
        return "Aetherhaven/MuseumPlacard" + part + (diamond ? "_Diamond.ui" : ".ui");
    }


    private final UUID townId;
    private final String roomId;
    @Nullable
    private final String mountId;
    @Nullable
    private final String habitatId;
    @Nullable
    private Message note;
    /** A take-back this page asked for and that has not answered yet: a second click asks nothing (review). */
    private boolean taking;

    private MuseumPlacardPage(@Nonnull PlayerRef player, @Nonnull UUID townId, @Nonnull String roomId, @Nullable String mountId, @Nullable String habitatId) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        var styles = com.hexvane.aetherhaven.ui.PlayerUiStyle.available();
        diamond = styles != null && styles.usesDiamond(player);
        this.townId = townId;
        this.roomId = roomId;
        this.mountId = mountId;
        this.habitatId = habitatId;
    }

    /**
     * World thread of the interior, never inside an interaction tick. Opens the Placard of a mount (or of the set
     * whose Set_Plaque this is). Returns false when nothing was opened, so the caller may fall back to its chat line.
     */
    public static boolean openMount(
        @Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store, @Nonnull PlayerRef playerRef, @Nonnull UUID townId,
        @Nonnull String roomId, @Nonnull String mountId
    ) {
        if (MuseumPlanGenerator.current().mount(roomId, mountId) == null) {
            return false;
        }
        return open(player, store, new MuseumPlacardPage(playerRef, townId, roomId, mountId, null));
    }

    /** The same for a habitat: opened from its Resident Board, Keeper's Hatch or Release Gate with an empty hand. */
    public static boolean openHabitat(
        @Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store, @Nonnull PlayerRef playerRef, @Nonnull UUID townId,
        @Nonnull String roomId, @Nonnull String habitatId
    ) {
        if (MuseumPlanGenerator.current().habitat(roomId, habitatId) == null) {
            return false;
        }
        return open(player, store, new MuseumPlacardPage(playerRef, townId, roomId, null, habitatId));
    }

    private static boolean open(@Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store, @Nonnull MuseumPlacardPage page) {
        if (!player.isValid() || !MuseumService.available() || MuseumScreenUse.town(page.townId) == null) {
            return false;
        }
        Player component = store.getComponent(player, Player.getComponentType());
        if (component == null) {
            return false;
        }
        component.getPageManager().openCustomPage(player, store, page);
        return true;
    }

    /** Called once from MuseumBootstrap.register. Nothing to register: the page is opened only by the calls above. */
    static void register(@Nonnull AetherhavenPlugin core) {}

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store) {
        b.append(document(""));
        if (!fill(b, e)) {
            close();
        }
    }

    /** Draws everything that changes. False when the mount, habitat or town is gone. */
    private boolean fill(@Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e) {
        TownRecord town = MuseumScreenUse.town(townId);
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        if (town == null) {
            return false;
        }
        boolean member = town.hasMemberOrOwner(playerRef.getUuid());
        TownMuseum museum = town.peekMuseum();
        b.set("#PlacardCloseText.TextSpans", Message.translation(U + "close"));
        e.addEventBinding(CustomUIEventBindingType.Activating, "#PlacardClose", EventData.of("Action", "Close"), false);
        b.clear("#PlacardSeats");
        b.clear("#PlacardCards");
        if (mountId != null) {
            MuseumMount mount = plan.mount(roomId, mountId);
            if (mount == null) {
                return false;
            }
            fillMount(b, e, plan, mount, museum, member);
        } else {
            MuseumHabitat habitat = habitatId == null ? null : plan.habitat(roomId, habitatId);
            if (habitat == null) {
                return false;
            }
            fillHabitat(b, e, plan, habitat, museum, member);
        }
        return true;
    }

    private void fillMount(
        @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull MuseumPlanGenerator.Plan plan, @Nonnull MuseumMount mount,
        @Nullable TownMuseum museum, boolean member
    ) {
        MuseumWing wing = MuseumCatalog.current().wing(mount.wingId());
        List<MuseumSeat> seats = placed(mount.seats());
        String setId = null;
        for (MuseumSeat seat : seats) {
            if (seat.setId() != null) {
                setId = seat.setId();
                break;
            }
        }
        MuseumWing.ExhibitSet set = wing == null ? null : wing.set(setId);
        MuseumFixtureKind kind = MuseumFixtureKinds.of(mount.kind());
        Message fixtureName = kind == null ? Message.raw(mount.kind()) : UiMaterialLabels.itemNameMessage(kind.block());
        Message setName = set == null || set.nameLangKey() == null ? null : Message.translation(set.nameLangKey());
        MuseumPlanGenerator.Room room = plan.room(roomId);
        b.set("#PlacardTitle.TextSpans", setName != null ? setName : fixtureName);
        b.set("#PlacardKind.TextSpans", setName != null ? fixtureName : room == null ? Message.raw("") : MuseumScreenUse.roomName(room));
        b.set("#PlacardLine.TextSpans", wing == null || wing.descriptionLangKey().isEmpty() ? Message.raw("") : Message.translation(wing.descriptionLangKey()));
        b.set("#PlacardSeats.Visible", true);
        b.set("#PlacardCards.Visible", false);
        if (seats.isEmpty()) {
            b.set("#PlacardFootNote.TextSpans", Message.translation(U + "placard.spare"));
        }
        int shownHere = 0;
        for (int index = 0; index < seats.size(); index++) {
            MuseumSeat seat = seats.get(index);
            String itemId = seat.itemId();
            TownMuseum.Donation donation = museum == null ? null : museum.donation(seat.wingId(), itemId);
            String row = "#PlacardSeats[" + index + "]";
            b.append("#PlacardSeats", document("Seat"));
            b.set(row + " #SeatIcon.ItemId", itemId);
            b.set(row + " #SeatShade.Visible", donation == null);
            b.set(row + " #SeatName.Visible", donation != null);
            b.set(row + " #SeatMissing.Visible", donation == null);
            if (donation != null) {
                shownHere++;
                b.set(row + " #SeatName.TextSpans", UiMaterialLabels.itemNameMessage(itemId));
                // m2-play-code: a note lodged from a member's reading says so (the Curator's copy; no Take back).
                b.set(row + " #SeatNote.TextSpans", MuseumStacks.isCuratorCopy(donation.stack())
                    ? Message.translation(U + "placard.copied").param("given", given(donation)) : given(donation));
                boolean take = member && MuseumTakeBack.possible(museum, seat.wingId(), itemId);
                b.set(row + " #SeatTake.Visible", take);
                if (take) {
                    b.set(row + " #SeatTakeText.TextSpans", Message.translation(U + "placard.takeBack"));
                    e.addEventBinding(CustomUIEventBindingType.Activating, row + " #SeatTake",
                        EventData.of("Action", "Take").append("Key", seat.wingId() + ":" + itemId), false);
                }
            } else {
                b.set(row + " #SeatMissing.TextSpans", Message.translation(U + "placard.missing"));
                b.set(row + " #SeatNote.TextSpans", hint(wing, itemId));
            }
        }
        int shown;
        int total;
        if (set != null && wing != null) {
            List<MuseumWing.Exhibit> members = wing.exhibitsOf(set.id());
            total = members.size();
            int count = 0;
            for (MuseumWing.Exhibit exhibit : members) {
                if (MuseumPolicy.shown(museum, wing, exhibit.itemId())) {
                    count++;
                }
            }
            shown = count;
            b.set("#PlacardTally.TextSpans", Message.translation(U + "placard.tally.set").param("set", setName != null ? setName : Message.raw(set.id()))
                .param("shown", Integer.toString(shown)).param("total", Integer.toString(total)));
        } else {
            shown = shownHere;
            total = seats.size();
            b.set("#PlacardTally.TextSpans", Message.translation(U + "placard.tally.mount")
                .param("shown", Integer.toString(shown)).param("total", Integer.toString(total)));
        }
        boolean complete = total > 0 && shown >= total;
        b.set("#PlacardBar.Value", MuseumLedgerRules.fraction(shown, total));
        b.set("#PlacardSeal.Visible", complete);
        MuseumWing.SetReward reward = set == null ? null : set.reward();
        boolean showReward = reward != null && (reward.goldCoins() > 0 || !reward.items().isEmpty());
        b.set("#PlacardRewardHead.Visible", showReward);
        b.set("#PlacardRewardSlot.Visible", showReward);
        if (showReward) {
            b.set("#PlacardRewardHead.TextSpans", Message.translation(U + "placard.rewardHead"));
            var first = reward.items().isEmpty() ? null : reward.items().getFirst();
            b.set("#PlacardRewardIcon.ItemId", first == null ? GoldCoinPayment.coinItemId() : first.itemId());
            b.set("#PlacardRewardCount.Text", first == null ? Integer.toString(reward.goldCoins()) : Integer.toString(first.count()));
        }
        b.set("#PlacardNext.TextSpans", complete ? Message.translation(U + "placard.complete")
            : !showReward ? Message.raw("")
            : reward.goldCoins() > 0 ? Message.translation(U + "placard.rewardCoins").param("coins", Integer.toString(reward.goldCoins()))
            : Message.translation(U + "placard.reward"));
        if (!seats.isEmpty()) {
            b.set("#PlacardFootNote.TextSpans", note != null ? note : Message.translation(U + (member ? "placard.foot.member" : "placard.foot.guest")));
        }
    }

    private void fillHabitat(
        @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull MuseumPlanGenerator.Plan plan, @Nonnull MuseumHabitat habitat,
        @Nullable TownMuseum museum, boolean member
    ) {
        MuseumWing wing = MuseumCatalog.current().wing(habitat.wingId());
        List<MuseumSeat> residents = placed(habitat.residents());
        b.set("#PlacardTitle.TextSpans", Message.translation(habitat.titleLangKey()));
        b.set("#PlacardKind.TextSpans", Message.translation(U + "habitat.kind"));
        b.set("#PlacardLine.TextSpans", Message.translation(U + "habitat.line"));
        b.set("#PlacardSeats.Visible", false);
        b.set("#PlacardCards.Visible", true);
        int shown = 0;
        for (int index = 0; index < residents.size(); index++) {
            MuseumSeat seat = residents.get(index);
            String itemId = seat.itemId();
            TownMuseum.Donation donation = museum == null ? null : museum.donation(seat.wingId(), itemId);
            String card = "#PlacardCards[" + index + "]";
            b.append("#PlacardCards", document("Resident"));
            b.set(card + " #ResIcon.ItemId", itemId);
            b.set(card + " #ResShade.Visible", donation == null);
            if (donation != null) {
                shown++;
                b.set(card + " #ResName.TextSpans", UiMaterialLabels.itemNameMessage(itemId));
                b.set(card + " #ResNote.TextSpans", given(donation));
                // D4: a living exhibit can be taken back like any other (MuseumTakeBack removes the creature).
                boolean take = member && MuseumTakeBack.possible(museum, seat.wingId(), itemId);
                b.set(card + " #ResTake.Visible", take);
                if (take) {
                    b.set(card + " #ResTakeText.TextSpans", Message.translation(U + "placard.takeBack"));
                    e.addEventBinding(CustomUIEventBindingType.Activating, card + " #ResTake",
                        EventData.of("Action", "Take").append("Key", seat.wingId() + ":" + itemId), false);
                }
            } else {
                b.set(card + " #ResName.TextSpans", Message.translation(U + "placard.missing"));
                b.set(card + " #ResNote.TextSpans", hint(wing, itemId));
            }
        }
        int total = residents.size();
        b.set("#PlacardTally.TextSpans", Message.translation(U + "habitat.tally")
            .param("shown", Integer.toString(shown)).param("total", Integer.toString(total)));
        b.set("#PlacardBar.Value", MuseumLedgerRules.fraction(shown, total));
        b.set("#PlacardSeal.Visible", total > 0 && shown >= total);
        b.set("#PlacardRewardHead.Visible", false);
        b.set("#PlacardRewardSlot.Visible", false);
        List<int[]> thresholds = new ArrayList<>();
        if (habitat.fillAt() > 0) {
            thresholds.add(new int[] {habitat.fillAt()});
        }
        for (MuseumSetPiece piece : plan.setPieces()) {
            if (piece.room().equals(roomId) && piece.when().habitatCount().containsKey(habitat.id())) {
                thresholds.add(piece.when().habitatCount().get(habitat.id()));
            }
        }
        int next = MuseumLedgerRules.nextThreshold(shown, thresholds);
        b.set("#PlacardNext.TextSpans", total > 0 && shown >= total ? Message.translation(U + "habitat.full")
            : next > 0 ? Message.translation(U + "habitat.next").param("count", Integer.toString(next)) : Message.raw(""));
        b.set("#PlacardFootNote.TextSpans", note != null ? note : Message.translation(U + (member ? "habitat.foot" : "placard.foot.guest")));
    }

    /**
     * Rules 8: the client's key is honoured only when it names a piece of a place of THIS page's own mount, or a
     * resident of its own habitat. Null when it does not.
     */
    @Nullable
    private MuseumSeat ownSeat(@Nonnull String wingId, @Nonnull String itemId) {
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        List<MuseumSeat> seats;
        if (mountId != null) {
            MuseumMount mount = plan.mount(roomId, mountId);
            seats = mount == null ? List.of() : mount.seats();
        } else {
            MuseumHabitat habitat = habitatId == null ? null : plan.habitat(roomId, habitatId);
            seats = habitat == null ? List.of() : habitat.residents();
        }
        for (MuseumSeat seat : placed(seats)) {
            if (itemId.equals(seat.itemId()) && wingId.equals(seat.wingId())) {
                return seat;
            }
        }
        return null;
    }

    /** The places that name a piece, in seat order; spare places are left out. */
    @Nonnull
    private static List<MuseumSeat> placed(@Nonnull List<MuseumSeat> seats) {
        List<MuseumSeat> out = new ArrayList<>();
        for (MuseumSeat seat : seats) {
            if (seat.itemId() != null && !seat.itemId().isEmpty()) {
                out.add(seat);
            }
        }
        return out;
    }

    @Nonnull
    private static Message hint(@Nullable MuseumWing wing, @Nonnull String itemId) {
        MuseumWing.Exhibit exhibit = wing == null ? null : wing.exhibit(itemId);
        return exhibit == null || exhibit.hintLangKey() == null ? Message.translation(U + "placard.missingNoHint") : Message.translation(exhibit.hintLangKey());
    }

    @Nonnull
    static Message given(@Nonnull TownMuseum.Donation donation) {
        if (donation.donor() == null || donation.donor().isEmpty()) {
            return Message.translation(U + "placard.givenUnknown");
        }
        Long day = donation.day();
        return day == null ? Message.translation(U + "placard.givenNoDay").param("donor", donation.donor())
            : Message.translation(U + "placard.given").param("donor", donation.donor()).param("day", AetherhavenCalendar.formatDateFromEpochDay(day));
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        if (data.action == null || "Close".equals(data.action)) {
            close();
            return;
        }
        if ("Take".equals(data.action) && data.key != null && data.key.indexOf(':') > 0) {
            if (taking) {
                return;
            }
            TownRecord town = MuseumScreenUse.town(townId);
            if (town == null || !town.hasMemberOrOwner(playerRef.getUuid())) {
                note = Message.translation(U + "placard.foot.guest");
                refresh();
                return;
            }
            int colon = data.key.indexOf(':');
            String wingId = data.key.substring(0, colon);
            String itemId = data.key.substring(colon + 1);
            // Rules 8: whatever key the client sent, only a piece of this page's own mount or habitat is taken back.
            // The button may also be stale (another member took it, the page was open a while): ask the rule again.
            if (ownSeat(wingId, itemId) == null || !MuseumTakeBack.possible(town.peekMuseum(), wingId, itemId)) {
                note = Message.translation(U + "placard.tookFailed");
                refresh();
                return;
            }
            World world = store.getExternalData().getWorld();
            PlayerRef taker = ref.isValid() ? store.getComponent(ref, PlayerRef.getComponentType()) : null;
            if (taker == null) {
                return;
            }
            // The take-back works on the town's own thread and hands the stack over; this page only asks and redraws.
            // One request at a time: a double click (or a binding sent twice by a redraw) must not ask twice.
            taking = true;
            java.util.concurrent.CompletableFuture<MuseumTakeBack.Outcome> asked;
            try {
                // run, not takeBack: the page must know whether the stack reached the pack or is owed at the Door.
                // The same 20 s answer as takeBack: a late answer still finishes the work, the page shows the failure line.
                asked = MuseumTakeBack.run(world, new MuseumDonations.PlayerDonor(ref, taker), townId, wingId, itemId)
                    .completeOnTimeout(MuseumTakeBack.Outcome.refused("no answer in 20 s"), 20, java.util.concurrent.TimeUnit.SECONDS)
                    .exceptionally(error -> MuseumTakeBack.Outcome.refused("error: " + error));
            } catch (RuntimeException refused) {
                taking = false;
                note = Message.translation(U + "placard.tookFailed");
                refresh();
                return;
            }
            asked.whenComplete((outcome, error) -> world.execute(() -> {
                taking = false;
                boolean ok = error == null && outcome != null && outcome.ok();
                note = !ok ? Message.translation(U + "placard.tookFailed")
                    : outcome.owed() ? Message.translation(L + "placard.tookOwed")
                    : Message.translation(U + "placard.took");
                refresh();
            }));
        }
    }

    private void refresh() {
        if (isDismissed()) {
            return;
        }
        UICommandBuilder b = new UICommandBuilder();
        UIEventBuilder e = new UIEventBuilder();
        if (fill(b, e)) {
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
