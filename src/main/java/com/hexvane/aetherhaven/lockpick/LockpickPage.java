package com.hexvane.aetherhaven.lockpick;

import com.hexvane.aetherhaven.construction.PlotMaterialDepositService;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.ui.AetherhavenInteractiveCustomUIPage;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * The lock of the strongbox in the hand of the player, played in beats: every press tries one pin at one height. Each
 * press checks again that the player still carries the box and a lockpick, so nothing can be opened from a stale page.
 */
public final class LockpickPage extends AetherhavenInteractiveCustomUIPage<LockpickPage.Data> {
    public static final String PAGE_ID = "AetherhavenLockpick";
    private static final String PIN = "Aetherhaven/LockpickPin.ui";
    private static final String PIN_LABEL = "Aetherhaven/LockpickPinLabel.ui";
    private static final String TILE = "Aetherhaven/LockpickTile.ui";
    private static final String LOOT = "Aetherhaven/LockpickLoot.ui";

    private final String tierId;
    private boolean appended;
    @Nullable private String status;
    /** What the box held, once it is open. */
    @Nullable private List<StrongboxTier.Drop> loot;
    /** The finished lock, kept for the picture after its box is gone. */
    @Nullable private LockPuzzle finished;
    private boolean cleanOpen;
    private int knownExperience;

    public LockpickPage(@Nonnull PlayerRef player, @Nonnull String tierId) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.tierId = tierId;
    }

    @Override
    public void build(
        @Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store
    ) {
        fill(ref, b, e, store);
    }

    /** Draws the whole page. False when the page had to close instead. */
    private boolean fill(Ref<EntityStore> ref, UICommandBuilder b, UIEventBuilder e, Store<EntityStore> store) {
        LockpickCatalog catalog = LockpickCatalog.get();
        StrongboxTier tier = catalog.byId(tierId);
        ItemContainer pack = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
        if (tier == null || pack == null || !AetherhavenFeatures.isLoaded(AetherhavenPluginIds.LOCKPICKING)) {
            close();
            return false;
        }
        List<StrongboxTier.Drop> drops = loot;
        LockPuzzle open = finished;
        boolean done = drops != null && open != null;
        if (!done && InventoryMaterials.count(pack, tier.itemId()) < 1) {
            close();
            return false;
        }
        UUID player = playerRef.getUuid();
        LockpickSkill skill = catalog.skill();
        int experience = Math.max(knownExperience, LockpickService.experience(ref, store, player));
        int level = skill.level(experience);
        LockPuzzle puzzle = done ? open : LockpickSessions.lockFor(player, tier, level);
        int picks = InventoryMaterials.count(pack, LockpickCatalog.LOCKPICK_ITEM);
        if (!appended) {
            b.append("Aetherhaven/LockpickPage.ui");
            appended = true;
            e.addEventBinding(CustomUIEventBindingType.Activating, "#Done", EventData.of("Action", "Close"), false);
        }
        b.set("#BoxIcon.ItemId", tier.itemId());
        b.set("#BoxName.Text", tier.name());
        b.set("#BoxTier.Text", puzzle.pins() + " PINS, HEIGHTS 1 TO " + puzzle.heights());
        int left = puzzle.capacity() - puzzle.tension();
        b.set("#Tension.Value", done ? 0f : puzzle.tension() / (float) puzzle.capacity());
        b.set("#TensionText.Text", done ? "The lock is open."
            : left == 1 ? "One more wrong try breaks a lockpick."
            : left + " wrong tries left before a lockpick breaks.");
        b.set("#PickIcon.ItemId", LockpickCatalog.LOCKPICK_ITEM);
        b.set("#PickCount.Text", picks == 1 ? "1 lockpick" : picks + " lockpicks");
        b.set("#PickBroken.Text", puzzle.brokenPicks() == 0 ? "None broken on this lock"
            : puzzle.brokenPicks() + " broken on this lock");
        int next = skill.nextLevelAt(level);
        b.set("#SkillLevel.Text", "Level " + level + " of " + LockpickSkill.MAX_LEVEL);
        b.set("#SkillBar.Value", skill.progress(experience));
        b.set("#SkillText.Text", next < 0 ? "A master of locks. Four extra wrong tries are forgiven."
            : experience + " of " + next + " experience. Each level forgives one more wrong try.");
        b.clear("#PinLabels");
        b.clear("#Pins");
        for (int pin = 0; pin < puzzle.pins(); pin++) {
            b.append("#PinLabels", PIN_LABEL);
            String label = "#PinLabels[" + pin + "]";
            b.set(label + " #PinName.Text", "PIN " + (pin + 1));
            b.set(label + " #PinState.Text", puzzle.isSet(pin) ? "Set"
                : puzzle.isFound(pin) ? "Slipped" : puzzle.candidates(pin) == 1 ? "1 height left" : puzzle.candidates(pin) + " heights left");
            b.append("#Pins", PIN);
            String column = "#Pins[" + pin + "]";
            boolean found = puzzle.isFound(pin);
            for (int row = 0; row < puzzle.heights(); row++) {
                int height = puzzle.heights() - row;
                b.append(column, TILE);
                String tile = column + "[" + row + "] #Tile";
                LockPuzzle.Cell cell = puzzle.cell(pin, height);
                boolean pressable = !done && picks > 0 && puzzle.canProbe(pin, height);
                b.set(tile + " #TileHeight.Text", Integer.toString(height));
                b.set(tile + " #TileHeight.Visible", cell == LockPuzzle.Cell.UNKNOWN);
                b.set(tile + " #TileLow.Visible", !found && cell == LockPuzzle.Cell.TOO_LOW);
                b.set(tile + " #TileHigh.Visible", !found && cell == LockPuzzle.Cell.TOO_HIGH);
                b.set(tile + " #TileOff.Visible", found && cell != LockPuzzle.Cell.SET && cell != LockPuzzle.Cell.KNOWN);
                b.set(tile + " #TileSet.Visible", cell == LockPuzzle.Cell.SET);
                b.set(tile + " #TileSlipped.Visible", cell == LockPuzzle.Cell.KNOWN);
                b.set(tile + ".Disabled", !pressable);
                b.set(tile + ".TooltipText", switch (cell) {
                    case SET -> "This pin is set at height " + height + ".";
                    case KNOWN -> "This pin slipped. Press here to set it again. It adds no tension.";
                    case TOO_LOW -> found ? "Not where this pin sits." : "Too low. This pin sits higher.";
                    case TOO_HIGH -> found ? "Not where this pin sits." : "Too high. This pin sits lower.";
                    case UNKNOWN -> picks > 0 ? "Try pin " + (pin + 1) + " at height " + height + "." : "You need a lockpick to try this.";
                });
                if (pressable) {
                    e.addEventBinding(
                        CustomUIEventBindingType.Activating, tile, EventData.of("Action", "Probe").append("Key", pin + ":" + height), false);
                }
            }
        }
        b.set("#Status.Text", status != null ? status
            : picks < 1 ? "You have no lockpicks. Craft five from 5 iron bars at the Town Planning Desk, or buy them from the Merchant."
            : puzzle.beats() > 0 ? "You pick up where you left off. The lock remembers every try."
            : "Every pin hides one height. Find them all to open the box.");
        b.set("#LootTitle.Text", done && cleanOpen ? "INSIDE THE BOX, WITH A CLEAN OPEN BONUS" : "INSIDE THE BOX");
        b.set("#LootHint.Visible", !done);
        b.set("#Loot.Visible", done);
        b.clear("#Loot");
        if (done) {
            for (int i = 0; i < drops.size(); i++) {
                StrongboxTier.Drop drop = drops.get(i);
                b.append("#Loot", LOOT);
                String slot = "#Loot[" + i + "] #LootSlot";
                b.set(slot + " #LootIcon.ItemId", drop.itemId());
                b.set(slot + " #LootCount.Text", "x" + drop.count());
                b.set(slot + " #LootBonus.Visible", drop.bonus());
            }
        }
        return true;
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        if ("Close".equals(data.action)) {
            close();
            return;
        }
        if ("Probe".equals(data.action) && loot == null) {
            probe(ref, store, data.key);
        }
        UICommandBuilder b = new UICommandBuilder();
        UIEventBuilder e = new UIEventBuilder();
        if (fill(ref, b, e, store)) {
            sendUpdate(b, e, false);
        }
    }

    private void probe(Ref<EntityStore> ref, Store<EntityStore> store, @Nullable String key) {
        LockpickCatalog catalog = LockpickCatalog.get();
        StrongboxTier tier = catalog.byId(tierId);
        ItemContainer pack = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
        Player playerEntity = store.getComponent(ref, Player.getComponentType());
        String[] parts = key == null ? new String[0] : key.split(":");
        if (tier == null || pack == null || playerEntity == null || parts.length != 2
            || !AetherhavenFeatures.isLoaded(AetherhavenPluginIds.LOCKPICKING)
            || InventoryMaterials.count(pack, tier.itemId()) < 1) {
            return;
        }
        int pin;
        int height;
        try {
            pin = Integer.parseInt(parts[0]);
            height = Integer.parseInt(parts[1]);
        } catch (NumberFormatException ex) {
            return;
        }
        if (InventoryMaterials.count(pack, LockpickCatalog.LOCKPICK_ITEM) < 1) {
            status = "You have no lockpicks left. The box keeps its lock until you come back with more.";
            return;
        }
        UUID player = playerRef.getUuid();
        LockpickSkill skill = catalog.skill();
        int level = skill.level(LockpickService.experience(ref, store, player));
        LockPuzzle puzzle = LockpickSessions.lockFor(player, tier, level);
        LockPuzzle.Beat beat = puzzle.probe(pin, height);
        if (beat.answer() == LockPuzzle.Answer.IGNORED) {
            return;
        }
        if (beat.pickBroke()) {
            pack.removeItemStack(new ItemStack(LockpickCatalog.LOCKPICK_ITEM, 1));
        }
        String heard = switch (beat.answer()) {
            case SET -> "Pin " + (pin + 1) + " clicks into place.";
            case TOO_LOW -> "Too low. Pin " + (pin + 1) + " sits higher.";
            case TOO_HIGH -> "Too high. Pin " + (pin + 1) + " sits lower.";
            case IGNORED -> "";
        };
        if (beat.pickBroke()) {
            heard += beat.slippedPin() >= 0
                ? " The lockpick snapped and pin " + (beat.slippedPin() + 1) + " slipped loose."
                : " The lockpick snapped.";
            if (InventoryMaterials.count(pack, LockpickCatalog.LOCKPICK_ITEM) < 1) {
                heard += " That was your last one.";
            }
        }
        status = heard;
        if (!beat.opened()) {
            return;
        }
        if (!pack.removeItemStack(new ItemStack(tier.itemId(), 1)).succeeded()) {
            // The lock is open but its box is gone: forget it, or the next box of this tier would show an opened lock.
            LockpickSessions.finish(player, tier);
            status = "The strongbox is no longer in your pack.";
            return;
        }
        // The box is gone, so its lock is too, whatever happens while the loot is handed out.
        LockpickSessions.finish(player, tier);
        boolean clean = puzzle.clean();
        List<StrongboxTier.Drop> drops = tier.rollLoot(new Random(), clean, LockpickCatalog.GOLD_ITEM, LockpickService::itemExists);
        List<ItemStack> stacks = new ArrayList<>();
        for (StrongboxTier.Drop drop : drops) {
            stacks.add(new ItemStack(drop.itemId(), drop.count()));
        }
        // A full pack must not swallow the loot: what does not fit falls at the player's feet.
        TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (transform != null) {
            PlotMaterialDepositService.refundItemStacksToPlayer(
                playerEntity, ref, store, stacks, new Vector3d(transform.getPosition()));
        } else {
            for (ItemStack stack : stacks) {
                playerEntity.giveItem(stack, ref, store);
            }
        }
        int total = LockpickService.recordOpened(ref, store, player, tier, clean);
        knownExperience = total;
        finished = puzzle;
        loot = drops;
        cleanOpen = clean;
        int gained = tier.experience() + (clean ? tier.cleanExperience() : 0);
        status = (clean ? "A clean open! Not one lockpick broke." : "The lock springs open.")
            + " You gain " + gained + " lockpicking experience."
            + (skill.level(total) > level ? " You reached level " + skill.level(total) + "." : "");
    }

    /** What a press sends back. */
    public static final class Data {
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
            .append(new KeyedCodec<>("Key", Codec.STRING), (d, v) -> d.key = v, d -> d.key).add()
            .build();
        String action;
        String key;
    }
}
