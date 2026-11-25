package com.hexvane.aetherhaven.ui;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.economy.GoldCoinPayment.SpendBreakdown;
import com.hexvane.aetherhaven.geode.GeodeChoiceRule;
import com.hexvane.aetherhaven.geode.GeodeCrack;
import com.hexvane.aetherhaven.geode.GeodeLootFiles;
import com.hexvane.aetherhaven.geode.GeodeLootTable;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPlayerResolution;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Opening geodes: the Blacksmith charges {@link AetherhavenConstants#GEODE_OPEN_GOLD_COST} gold per geode, the geode
 * anvil charges nothing. The geode is shown whole, then broken open with its inside, and "Open another" cracks the next
 * one straight away. When {@link GeodeChoiceRule} gives the town three choices, the broken geode shows three pockets and
 * the player keeps one; the rolls and the rules live in {@link GeodeCrack}, kept for as long as this page is open.
 */
public final class GeodeOpenPage extends AetherhavenInteractiveCustomUIPage<GeodeOpenPage.PageData> {
    private static final String LANG = "aetherhaven_jewelry_geode.aetherhaven.";
    /** The stone cracking open, and the small chime of picking a pocket. */
    private static final String SOUND_CRACK = "Aetherhaven_Geode_Crack";
    private static final String SOUND_PICK = "Aetherhaven_Geode_Pick";
    private static final int POCKETS = 3;

    private final boolean chargeGold;
    /** 0 follows {@link GeodeChoiceRule}; the test command forces 3. */
    private final int forcedChoices;
    private final GeodeCrack crack;
    private boolean templateAppended;
    /** The last thing that went wrong or right, shown under the stone; null shows the stage's own line. */
    @Nullable
    private Message note;

    public GeodeOpenPage(@Nonnull PlayerRef playerRef) {
        this(playerRef, true);
    }

    /**
     * @param chargeGold when true, deducts {@link AetherhavenConstants#GEODE_OPEN_GOLD_COST} per open (blacksmith); when false, only consumes the geode (anvil block).
     */
    public GeodeOpenPage(@Nonnull PlayerRef playerRef, boolean chargeGold) {
        this(playerRef, chargeGold, 0);
    }

    /** @param forcedChoices 1 or 3 to ignore the town's rule (the {@code /ah test geodechoice} check, or {@code --mode=single}); 0 to follow it */
    public GeodeOpenPage(@Nonnull PlayerRef playerRef, boolean chargeGold, int forcedChoices) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, PageData.CODEC);
        this.chargeGold = chargeGold;
        this.forcedChoices = forcedChoices;
        this.crack = new GeodeCrack(goldCost(chargeGold));
    }

    /** The fee for one geode on each route: the Blacksmith's dialogue charges, the geode anvil does not. */
    public static int goldCost(boolean chargeGold) {
        return chargeGold ? AetherhavenConstants.GEODE_OPEN_GOLD_COST : 0;
    }

    @Override
    public void build(
        @Nonnull Ref<EntityStore> ref,
        @Nonnull UICommandBuilder commandBuilder,
        @Nonnull UIEventBuilder eventBuilder,
        @Nonnull Store<EntityStore> store
    ) {
        boolean first = !templateAppended;
        if (first) {
            commandBuilder.append("Aetherhaven/GeodeOpen.ui");
            templateAppended = true;
        }
        AetherhavenUiLocalization.applyGeodeOpen(commandBuilder);
        CombinedItemContainer inv = InventoryComponent.getCombined(store, ref, InventoryComponent.ARMOR_HOTBAR_UTILITY_STORAGE);
        int left = inv == null ? 0 : inv.countItemStacks(s -> AetherhavenConstants.ITEM_GEODE.equals(s.getItemId()));
        draw(commandBuilder, crack.stage(), crack.insides(), crack.picked(), left, chargeGold, note);

        // The buttons are never remade, so they are bound once: the client keeps one binding per element and kind
        // (see PageDelta), and binding again on every refresh would only risk a press counting twice.
        if (!first) {
            return;
        }
        eventBuilder.addEventBinding(CustomUIEventBindingType.Activating, "#CrackButton", new EventData().append("Action", "Crack"), false);
        eventBuilder.addEventBinding(CustomUIEventBindingType.Activating, "#DoneButton", new EventData().append("Action", "Done"), false);
        for (int i = 0; i < POCKETS; i++) {
            eventBuilder.addEventBinding(
                CustomUIEventBindingType.Activating,
                "#Pocket" + (i + 1) + "Pick",
                new EventData().append("Action", "Pick").append("Slot", String.valueOf(i)),
                false
            );
        }
    }

    /** Every set the page sends, for one state. Static so a render test can list exactly these. */
    static void draw(
        @Nonnull UICommandBuilder b,
        @Nonnull GeodeCrack.Stage stage,
        @Nonnull List<ItemStack> insides,
        int picked,
        int left,
        boolean chargeGold,
        @Nullable Message note
    ) {
        boolean whole = stage == GeodeCrack.Stage.WHOLE;
        boolean single = stage == GeodeCrack.Stage.REVEALED;
        boolean pockets = stage == GeodeCrack.Stage.CHOOSING || stage == GeodeCrack.Stage.PICKED;
        boolean choosing = stage == GeodeCrack.Stage.CHOOSING;
        boolean empty = whole && left <= 0;

        b.set("#WholeArt.Visible", whole && !empty);
        b.set("#EmptyArt.Visible", empty);
        b.set("#CrackedArt.Visible", single);
        b.set("#PocketsArt.Visible", pockets);
        b.set("#SingleResult.Visible", single);
        b.set("#ChoiceResult.Visible", pockets);

        if (single && !insides.isEmpty()) {
            ItemStack got = insides.get(0);
            b.set("#SingleIcon.ItemId", got.getItemId());
            b.set("#SingleName.TextSpans", itemName(got));
            b.set("#SingleCount.TextSpans", Message.translation(LANG + "ui.geodeopen.countKept").param("count", got.getQuantity()));
        }
        for (int i = 0; i < POCKETS; i++) {
            String n = String.valueOf(i + 1);
            boolean has = pockets && i < insides.size();
            boolean lost = has && !choosing && i != picked;
            boolean kept = has && !choosing && i == picked;
            if (has) {
                ItemStack in = insides.get(i);
                b.set("#Pocket" + n + "Icon.ItemId", in.getItemId());
                b.set("#Choice" + n + "Name.TextSpans", itemName(in));
                b.set(
                    "#Choice" + n + "Count.TextSpans",
                    lost
                        ? Message.translation(LANG + "ui.geodeopen.lost")
                        : Message.translation(LANG + (kept ? "ui.geodeopen.countKept" : "ui.geodeopen.count")).param("count", in.getQuantity())
                );
            }
            b.set("#Pocket" + n + "Icon.Visible", has && !lost);
            b.set("#Pocket" + n + "Rubble.Visible", lost);
            b.set("#Pocket" + n + "Ring.Visible", kept);
            b.set("#Pocket" + n + "Pick.Visible", has && choosing);
        }

        b.set(
            "#LeftText.TextSpans",
            left <= 0
                ? Message.translation(LANG + "ui.geodeopen.leftNone")
                : left == 1
                    ? Message.translation(LANG + "ui.geodeopen.leftOne")
                    : Message.translation(LANG + "ui.geodeopen.leftMany").param("count", left)
        );
        b.set(
            "#FeeText.TextSpans",
            chargeGold
                ? Message.translation(LANG + "ui.geodeopen.feePaid").param("cost", goldCost(true))
                : Message.translation(LANG + "ui.geodeopen.feeFree")
        );

        String button = choosing ? "ui.geodeopen.pickFirst" : left <= 0 ? "ui.geodeopen.noneButton" : whole ? "ui.geodeopen.crack" : "ui.geodeopen.another";
        b.set("#CrackText.TextSpans", Message.translation(LANG + button));
        b.set("#CrackButton.Disabled", choosing || left <= 0);

        Message line = note;
        if (line == null) {
            if (choosing) {
                line = Message.translation(LANG + "ui.geodeopen.noteChoose");
            } else if (stage == GeodeCrack.Stage.PICKED && picked >= 0 && picked < insides.size()) {
                line = Message.translation(LANG + "ui.geodeopen.notePicked").param("itemName", itemName(insides.get(picked)));
            } else if (empty) {
                line = Message.translation(LANG + "ui.geodeopen.empty");
            } else if (whole) {
                line = Message.translation(LANG + "ui.geodeopen.noteWhole");
            } else {
                line = Message.raw("");
            }
        }
        b.set("#GeodeNote.TextSpans", line);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PageData data) {
        if (data.action == null) {
            return;
        }
        if (data.action.equalsIgnoreCase("Done")) {
            close();
            return;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        Player player = store.getComponent(ref, Player.getComponentType());
        PlayerRef pr = store.getComponent(ref, PlayerRef.getComponentType());
        CombinedItemContainer inv = InventoryComponent.getCombined(store, ref, InventoryComponent.ARMOR_HOTBAR_UTILITY_STORAGE);
        if (plugin == null || player == null || pr == null || inv == null) {
            return;
        }
        GeodeCrack.ContainerBag bag = new GeodeCrack.ContainerBag(inv, AetherhavenConstants.ITEM_GEODE, stack -> dropAtFeet(ref, store, stack));

        if (data.action.equalsIgnoreCase("Pick")) {
            int index;
            try {
                index = data.slot == null ? -1 : Integer.parseInt(data.slot.trim());
            } catch (NumberFormatException e) {
                return;
            }
            GeodeCrack.Outcome outcome = crack.pick(index, bag);
            if (outcome == GeodeCrack.Outcome.IGNORED) {
                return;
            }
            note = outcome == GeodeCrack.Outcome.NO_ROOM ? Message.translation(LANG + "ui.geodeopen.noteKeptFirst") : null;
            announceKept(pr);
            UiSoundEffects.play2dUi(ref, store, SOUND_PICK);
            refresh(ref, store);
            return;
        }
        if (!data.action.equalsIgnoreCase("Crack")) {
            return;
        }

        World world = store.getExternalData().getWorld();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        UUIDComponent uc = store.getComponent(ref, UUIDComponent.getComponentType());
        TownRecord town = uc != null ? TownPlayerResolution.resolveActiveTown(world, store, ref, tm) : null;
        boolean allowTreasury = uc != null && town != null && town.playerCanSpendTreasuryGold(uc.getUuid());
        int choices = forcedChoices > 0 ? forcedChoices : GeodeChoiceRule.choices(town);
        GeodeLootTable table = GeodeLootFiles.loadTable(plugin);

        GeodeCrack.Purse purse = new GeodeCrack.Purse() {
            private SpendBreakdown paid;

            @Override
            public boolean pay(int cost) {
                paid = GoldCoinPayment.trySpendReturningBreakdown(town, inv, cost, allowTreasury);
                if (paid != null && town != null && paid.fromTreasury() > 0L) {
                    tm.updateTown(town);
                }
                return paid != null;
            }

            @Override
            public void refund() {
                if (paid == null) {
                    return;
                }
                GoldCoinPayment.refund(town, player, ref, store, paid);
                paid = null;
                if (town != null) {
                    tm.updateTown(town);
                }
            }
        };

        GeodeCrack.Outcome outcome = crack.crack(bag, purse, table::rollStack, choices);
        note = switch (outcome) {
            case NO_ROOM -> Message.translation(LANG + "ui.geodeopen.noteNoRoom");
            case NO_GOLD -> Message.translation(LANG + "geode.open.insufficientGold");
            case NO_LOOT -> Message.translation(LANG + "ui.geodeopen.noteFailed");
            default -> null;
        };
        switch (outcome) {
            case OPENED -> {
                announceKept(pr);
                UiSoundEffects.play2dUi(ref, store, SOUND_CRACK);
            }
            case CHOOSE -> UiSoundEffects.play2dUi(ref, store, SOUND_CRACK);
            case NO_ROOM -> NotificationUtil.sendNotification(pr.getPacketHandler(), note, NotificationStyle.Warning);
            case NO_GOLD, NO_LOOT -> NotificationUtil.sendNotification(pr.getPacketHandler(), note, NotificationStyle.Danger);
            default -> {}
        }
        refresh(ref, store);
    }

    @Override
    public void onDismiss(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        // The first pocket is already in the bag; closing only settles the choice on it.
        if (crack.closeUnpicked() >= 0) {
            PlayerRef pr = store.getComponent(ref, PlayerRef.getComponentType());
            if (pr != null) {
                announceKept(pr);
            }
        }
        super.onDismiss(ref, store);
    }

    private void announceKept(@Nonnull PlayerRef pr) {
        ItemStack kept = crack.kept();
        if (kept == null) {
            return;
        }
        NotificationUtil.sendNotification(
            pr.getPacketHandler(),
            Message.translation(LANG + "geode.open.reward").param("amount", kept.getQuantity()).param("itemName", itemName(kept)),
            NotificationStyle.Success
        );
    }

    private static void dropAtFeet(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull ItemStack stack) {
        TransformComponent at = store.getComponent(ref, TransformComponent.getComponentType());
        if (at == null) {
            return;
        }
        Vector3d p = at.getPosition();
        Holder<EntityStore> holder = ItemComponent.generateItemDrop(store, stack, new Vector3d(p.x, p.y + 0.5, p.z), Rotation3f.ZERO, 0F, 0F, 0F);
        if (holder != null) {
            store.addEntity(holder, AddReason.SPAWN);
        }
    }

    @Nonnull
    static Message itemName(@Nonnull ItemStack stack) {
        Item it = stack.getItem();
        return it != null && it.getTranslationKey() != null && !it.getTranslationKey().isBlank()
            ? Message.translation(it.getTranslationKey())
            : Message.raw(stack.getItemId());
    }

    private void refresh(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder ev = new UIEventBuilder();
        build(ref, cmd, ev, store);
        sendUpdate(cmd, ev, false);
    }

    public static final class PageData {
        public static final BuilderCodec<PageData> CODEC = BuilderCodec.builder(PageData.class, PageData::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action)
            .add()
            .append(new KeyedCodec<>("Slot", Codec.STRING), (d, v) -> d.slot = v, d -> d.slot)
            .add()
            .build();

        @Nullable
        private String action;
        @Nullable
        private String slot;
    }
}
