package com.hexvane.aetherhaven.lockpick;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.PlotMaterialDepositService;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.lockpick.found.FoundStrongbox;
import com.hexvane.aetherhaven.lockpick.found.FoundStrongboxRules;
import com.hexvane.aetherhaven.lockpick.found.FoundStrongboxService;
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
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * The lock of the strongbox in the hand of the player, played in beats: every press tries one pin at one height. Each
 * press checks again that the player still carries the box and a lockpick, so nothing can be opened from a stale page.
 *
 * <p>The page draws the lock as a padlock on the box, cut away to show one bore per pin. The pick in the keyway moves to
 * the pin last tried, the tension wrench bends as wrong tries build up, and the press that changed something plays a
 * one-shot flourish (a glint where a pin sets, a snap where a pick breaks). The press that opens the lock springs the
 * shackle; a moment later the lid sounds, the burst shows in the world and the loot is revealed.
 */
public final class LockpickPage extends AetherhavenInteractiveCustomUIPage<LockpickPage.Data> {
    public static final String PAGE_ID = "AetherhavenLockpick";
    private final boolean diamond;
    private static final String PIN = "Aetherhaven/LockpickPin.ui";
    private static final String TILE = "Aetherhaven/LockpickTile.ui";
    private static final String LOOT = "Aetherhaven/LockpickLoot.ui";
    private static final String STUD = "Aetherhaven/LockpickStud.ui";
    private static final String TALLY = "Aetherhaven/LockpickTally.ui";
    private static final String FX_GLINT = "Aetherhaven/LockpickFxGlint.ui";
    private static final String FX_SNAP = "Aetherhaven/LockpickFxSnap.ui";
    private static final String FX_FLASH = "Aetherhaven/LockpickFxFlash.ui";
    private static final String FX_SHACKLE = "Aetherhaven/LockpickFxShackle.ui";
    /** Width of one bore and the inside width of the keyway the bores sit over, in the page's logical pixels. */
    private static final int BORE = 84;
    private static final int KEYWAY = 464;
    /** The shackle's spring plays for about this long before the lid lifts and the loot shows. */
    private static final long REVEAL_MS = 650L;
    private static final int MAX_TALLY = 5;

    /** What the last press did, kept only for the update that answers it so a flourish never plays twice. */
    private record Flourish(int pin, @Nonnull LockPuzzle.Answer answer, boolean pickBroke, boolean opened) {}

    private final String tierId;
    /** The strongbox standing in the world that this page picks in place, or null for the box in the hand. */
    @Nullable private final Vector3i boxAt;
    private boolean appended;
    @Nullable private String status;
    /** What the box held, once it is open. */
    @Nullable private List<StrongboxTier.Drop> loot;
    /** The finished lock, kept for the picture after its box is gone. */
    @Nullable private LockPuzzle finished;
    private boolean cleanOpen;
    private int knownExperience;
    /** The pin the pick last pushed; -1 until the first press of this page. */
    private int pickPin = -1;
    @Nullable private Flourish flourish;
    /** True once the lid has lifted and the loot is shown. */
    private boolean revealed;
    /** True for the one update that shows the loot appearing. */
    private boolean revealing;

    public LockpickPage(@Nonnull PlayerRef player, @Nonnull String tierId) {
        this(player, tierId, null);
    }

    /**
     * The lock of a strongbox standing in the world at {@code boxAt}: the same puzzle, kept on the box itself so it
     * survives a restart, with the loot popping out of the box instead of going into the pack.
     */
    public LockpickPage(@Nonnull PlayerRef player, @Nonnull String tierId, @Nullable Vector3i boxAt) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        var styles = com.hexvane.aetherhaven.ui.PlayerUiStyle.available();
        diamond = styles != null && styles.usesDiamond(player);
        this.tierId = tierId;
        this.boxAt = boxAt == null ? null : new Vector3i(boxAt);
    }

    /** The found box this page works, while it still stands locked; null for a held box or a box that is gone. */
    @Nullable
    private FoundStrongbox liveBox(@Nonnull Store<EntityStore> store) {
        if (boxAt == null) {
            return null;
        }
        FoundStrongbox box = FoundStrongboxService.boxAt(store.getExternalData().getWorld(), boxAt.x, boxAt.y, boxAt.z);
        return box == null || box.opened || !tierId.equals(box.tier) ? null : box;
    }

    /** The lock being worked: the box's own for a found box, the player's for the tier in the hand. */
    @Nullable
    private LockPuzzle lockOf(@Nonnull Store<EntityStore> store, @Nonnull UUID player, @Nonnull StrongboxTier tier, int level) {
        if (boxAt == null) {
            return LockpickSessions.lockFor(player, tier, level);
        }
        FoundStrongbox box = liveBox(store);
        return box == null ? null : FoundStrongboxService.lock(store.getExternalData().getWorld(), box, level);
    }

    @Override
    public void onDismiss(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        if (boxAt != null) {
            FoundStrongboxService.endPicking(store.getExternalData().getWorld(), boxAt.x, boxAt.y, boxAt.z, playerRef.getUuid());
        }
        super.onDismiss(ref, store);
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
        if (!done && (boxAt == null ? InventoryMaterials.count(pack, tier.itemId()) < 1 : liveBox(store) == null)) {
            close();
            return false;
        }
        UUID player = playerRef.getUuid();
        LockpickSkill skill = catalog.skill();
        int experience = Math.max(knownExperience, LockpickService.experience(ref, store, player));
        int level = skill.level(experience);
        LockPuzzle puzzle = done ? open : lockOf(store, player, tier, level);
        if (puzzle == null) {
            close();
            return false;
        }
        int finePicks = InventoryMaterials.count(pack, LockpickSpend.FINE_ITEM);
        int picks = LockpickSpend.usable(InventoryMaterials.count(pack, LockpickCatalog.LOCKPICK_ITEM), finePicks);
        Flourish beat = flourish;
        flourish = null;
        boolean showLoot = done && revealed;
        if (!appended) {
            b.append(diamond ? "Aetherhaven/LockpickPage_Diamond.ui" : "Aetherhaven/LockpickPage.ui");
            appended = true;
            e.addEventBinding(CustomUIEventBindingType.Activating, "#Done", EventData.of("Action", "Close"), false);
        }
        // The padlock is made of the metal of its box; a tier from another pack gets iron.
        String metal = switch (tier.id()) {
            case "wooden" -> "bronze";
            case "gilded" -> "gilded";
            default -> "iron";
        };
        b.set("#BodyBronze.Visible", metal.equals("bronze"));
        b.set("#BodyIron.Visible", metal.equals("iron"));
        b.set("#BodyGilded.Visible", metal.equals("gilded"));
        b.set("#BoxIcon.ItemId", tier.itemId());
        b.set("#BoxName.Text", tier.name());
        b.set("#BoxTier.Text", puzzle.pins() + " PINS, HEIGHTS 1 TO " + puzzle.heights());
        b.set("#PickIcon.ItemId", finePicks > 0 ? LockpickSpend.FINE_ITEM : LockpickCatalog.LOCKPICK_ITEM);
        b.set("#PickCount.Text", (picks == 1 ? "1 lockpick" : picks + " lockpicks") + (finePicks > 0 ? ", " + finePicks + " fine" : ""));
        b.set("#PickBroken.Text", puzzle.brokenPicks() == 0 ? "None broken on this lock"
            : puzzle.brokenPicks() + " broken on this lock");
        b.clear("#BrokenTally");
        for (int i = 0; i < Math.min(puzzle.brokenPicks(), MAX_TALLY); i++) {
            b.append("#BrokenTally", TALLY);
        }
        // Tension: one stud per wrong try the lock forgives; strained studs glow, the one that breaks a pick is ringed.
        int left = puzzle.capacity() - puzzle.tension();
        b.set("#TensionText.Text", done ? "The lock is open."
            : left == 1 ? "One more wrong try breaks a lockpick."
            : left + " wrong tries left before a lockpick breaks.");
        b.clear("#TensionStuds");
        for (int i = 0; i < puzzle.capacity(); i++) {
            b.append("#TensionStuds", STUD);
            boolean hot = !done && i < puzzle.tension();
            boolean last = !done && !hot && i == puzzle.capacity() - 1;
            String stud = "#TensionStuds[" + i + "]";
            b.set(stud + " #StudFree.Visible", !hot && !last);
            b.set(stud + " #StudHot.Visible", hot);
            b.set(stud + " #StudLast.Visible", last);
        }
        int bend = done || puzzle.tension() == 0 ? 0 : left == 1 ? 3 : puzzle.tension() * 2 < puzzle.capacity() ? 1 : 2;
        b.set("#Wrench0.Visible", bend == 0);
        b.set("#Wrench1.Visible", bend == 1);
        b.set("#Wrench2.Visible", bend == 2);
        b.set("#Wrench3.Visible", bend == 3);
        int next = skill.nextLevelAt(level);
        b.set("#SkillLevel.Text", "Level " + level + " of " + LockpickSkill.MAX_LEVEL);
        b.set("#SkillBar.Value", skill.progress(experience));
        b.set("#SkillText.Text", next < 0 ? "A master of locks. Four extra wrong tries are forgiven."
            : experience + " of " + next + " experience. Each level forgives one more wrong try.");
        b.clear("#Pins");
        for (int pin = 0; pin < puzzle.pins(); pin++) {
            b.append("#Pins", diamond ? "Aetherhaven/LockpickPin_Diamond.ui" : PIN);
            String bore = "#Pins[" + pin + "]";
            b.set(bore + " #PinName.Text", "PIN " + (pin + 1));
            b.set(bore + " #PinState.Text", puzzle.isSet(pin) ? "Set"
                : puzzle.isFound(pin) ? "Slipped" : puzzle.candidates(pin) == 1 ? "1 height left" : puzzle.candidates(pin) + " heights left");
            String cells = bore + " #PinCells";
            boolean found = puzzle.isFound(pin);
            for (int row = 0; row < puzzle.heights(); row++) {
                int height = puzzle.heights() - row;
                b.append(cells, diamond ? "Aetherhaven/LockpickTile_Diamond.ui" : TILE);
                String tile = cells + "[" + row + "] #Tile";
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
                // The pin that just set glints where it sits.
                if (beat != null && beat.pin() == pin && beat.answer() == LockPuzzle.Answer.SET && cell == LockPuzzle.Cell.SET) {
                    b.append(cells + "[" + row + "]", FX_GLINT);
                }
            }
        }
        // The pick: its tip under the pin last pushed, or resting at the mouth of the keyway.
        int first = (KEYWAY - puzzle.pins() * BORE) / 2;
        int tip = first + (pickPin >= 0 && pickPin < puzzle.pins() ? pickPin * BORE + BORE / 2 : -14);
        boolean snapped = beat != null && beat.pickBroke();
        b.set("#PickShaft.Visible", !snapped);
        b.set("#PickShaftBroken.Visible", snapped);
        b.setObject("#PickShaft.Anchor", anchor(-8, 22, Math.max(28, tip + 8), 12));
        b.setObject("#PickShaftBroken.Anchor", anchor(-8, 22, Math.max(28, tip - 10), 12));
        b.clear("#PickFx");
        b.setObject("#PickFx.Anchor", anchor(tip - 48, -4, 96, 64));
        if (snapped) {
            b.append("#PickFx", FX_SNAP);
        }
        // The shackle: shut, springing open on the press that opened it, then open.
        boolean springing = beat != null && beat.opened();
        b.set("#ShackleShut.Visible", !done);
        b.set("#ShackleOpen.Visible", done && !springing);
        b.clear("#ShackleFx");
        b.clear("#FlashFx");
        if (springing) {
            b.append("#ShackleFx", FX_SHACKLE);
            b.append("#FlashFx", FX_FLASH);
        }
        b.set("#Status.Text", status != null ? status
            : picks < 1 ? "You have no lockpicks. Craft three from an iron bar and linen scraps at the Town Planning Desk, or buy them from the Merchant."
            : puzzle.beats() > 0 ? "You pick up where you left off. The lock remembers every try."
            : "Every pin hides one height. Find them all to open the box.");
        b.set("#LootTitle.Text", showLoot && cleanOpen ? "INSIDE THE BOX, WITH A CLEAN OPEN BONUS"
            : done && !showLoot ? "THE LOCK GIVES" : "INSIDE THE BOX");
        b.set("#LootHint.Visible", !done);
        b.set("#Loot.Visible", showLoot);
        b.clear("#Loot");
        if (showLoot) {
            boolean glint = revealing;
            revealing = false;
            for (int i = 0; i < drops.size(); i++) {
                StrongboxTier.Drop drop = drops.get(i);
                b.append("#Loot", LOOT);
                String slot = "#Loot[" + i + "] #LootSlot";
                b.set(slot + " #LootIcon.ItemId", drop.itemId());
                b.set(slot + " #LootCount.Text", "x" + drop.count());
                b.set(slot + " #LootBonus.Visible", drop.bonus());
                if (glint) {
                    b.append("#Loot[" + i + "]", FX_GLINT);
                }
            }
        }
        return true;
    }

    @Nonnull
    private static Anchor anchor(int left, int top, int width, int height) {
        Anchor a = new Anchor();
        a.setLeft(Value.of(left));
        a.setTop(Value.of(top));
        a.setWidth(Value.of(width));
        a.setHeight(Value.of(height));
        return a;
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
            || (boxAt == null && InventoryMaterials.count(pack, tier.itemId()) < 1)) {
            return;
        }
        World world = store.getExternalData().getWorld();
        FoundStrongbox box = liveBox(store);
        if (boxAt != null) {
            if (box == null) {
                status = "This strongbox is already open.";
                return;
            }
            // Asked again on every press: it renews this player's hold on the box and refuses anyone else.
            if (FoundStrongboxService.beginPicking(world, box, playerRef.getUuid()) != FoundStrongboxRules.Refusal.NONE) {
                status = "Someone else is working this lock.";
                return;
            }
        }
        int pin;
        int height;
        try {
            pin = Integer.parseInt(parts[0]);
            height = Integer.parseInt(parts[1]);
        } catch (NumberFormatException ex) {
            return;
        }
        if (LockpickSpend.usable(InventoryMaterials.count(pack, LockpickCatalog.LOCKPICK_ITEM),
                InventoryMaterials.count(pack, LockpickSpend.FINE_ITEM)) < 1) {
            status = "You have no lockpicks left. The box keeps its lock until you come back with more.";
            return;
        }
        UUID player = playerRef.getUuid();
        LockpickSkill skill = catalog.skill();
        int level = skill.level(LockpickService.experience(ref, store, player));
        LockPuzzle puzzle = lockOf(store, player, tier, level);
        if (puzzle == null) {
            return;
        }
        LockPuzzle.Beat beat = puzzle.probe(pin, height);
        if (beat.answer() == LockPuzzle.Answer.IGNORED) {
            return;
        }
        if (box != null) {
            // On disk before anything is shown, so a restart keeps every pin this press set.
            FoundStrongboxService.recordPress(world, box, pin, height);
        }
        // How the press looks and sounds; the rules above and below are untouched by it.
        pickPin = pin;
        flourish = new Flourish(pin, beat.answer(), beat.pickBroke(), beat.opened());
        LockpickEffects.beat(ref, store, beat, box == null ? null : FoundStrongboxService.centre(box));
        boolean fineBroke = false;
        if (beat.pickBroke()) {
            // A Fine pick that breaks is still good as a plain one: swap it before the slip is shown.
            LockpickSpend.Change spend = LockpickSpend.onBreak(
                InventoryMaterials.count(pack, LockpickCatalog.LOCKPICK_ITEM), InventoryMaterials.count(pack, LockpickSpend.FINE_ITEM));
            fineBroke = spend.fineTaken() > 0;
            if (spend.fineTaken() > 0) {
                pack.removeItemStack(new ItemStack(LockpickSpend.FINE_ITEM, spend.fineTaken()));
            }
            if (spend.plainTaken() > 0) {
                pack.removeItemStack(new ItemStack(LockpickCatalog.LOCKPICK_ITEM, spend.plainTaken()));
            }
            if (spend.plainGiven() > 0) {
                ItemStack plain = new ItemStack(LockpickCatalog.LOCKPICK_ITEM, spend.plainGiven());
                if (!pack.addItemStack(plain).succeeded()) {
                    playerEntity.giveItem(plain, ref, store);
                }
            }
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
            if (fineBroke) {
                heard += " Your fine pick is still good as a plain one.";
            }
            if (LockpickSpend.usable(InventoryMaterials.count(pack, LockpickCatalog.LOCKPICK_ITEM),
                    InventoryMaterials.count(pack, LockpickSpend.FINE_ITEM)) < 1) {
                heard += " That was your last one.";
            }
        }
        status = heard;
        if (!beat.opened()) {
            return;
        }
        if (box != null) {
            openInPlace(ref, store, world, box, tier, puzzle, level, skill);
            return;
        }
        if (!pack.removeItemStack(new ItemStack(tier.itemId(), 1)).succeeded()) {
            // The lock is open but its box is gone: forget it, or the next box of this tier would show an opened lock.
            LockpickSessions.finish(player, tier);
            status = "The strongbox is no longer in your pack.";
            flourish = null;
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
        scheduleReveal(store.getExternalData().getWorld());
    }

    /** The lock of a box in the world gave: the lid lifts and the loot pops out of the box toward the picker. */
    private void openInPlace(
        Ref<EntityStore> ref, Store<EntityStore> store, World world, FoundStrongbox box, StrongboxTier tier, LockPuzzle puzzle,
        int level, LockpickSkill skill
    ) {
        boolean clean = puzzle.clean();
        TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
        List<StrongboxTier.Drop> drops = FoundStrongboxService.open(
            world, box, clean, transform == null ? null : new Vector3d(transform.getPosition()), new Random());
        if (drops.isEmpty()) {
            status = "This strongbox is already open.";
            flourish = null;
            return;
        }
        UUID player = playerRef.getUuid();
        int total = LockpickService.recordOpened(ref, store, player, tier, clean);
        knownExperience = total;
        finished = puzzle;
        loot = drops;
        cleanOpen = clean;
        int gained = tier.experience() + (clean ? tier.cleanExperience() : 0);
        status = (clean ? "A clean open! Not one lockpick broke." : "The lock springs open.")
            + " The loot spills out of the box. You gain " + gained + " lockpicking experience."
            + (skill.level(total) > level ? " You reached level " + skill.level(total) + "." : "");
        scheduleReveal(world);
    }

    /** After the shackle has sprung: the lid sounds, the burst shows in the world, and the page reveals the loot. */
    private void scheduleReveal(@Nonnull World world) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            revealed = true;
            return;
        }
        plugin.scheduleOnWorld(world, () -> {
            Ref<EntityStore> ref = playerRef.getReference();
            if (ref == null || !ref.isValid() || ref.getStore().getExternalData().getWorld() != world) {
                revealed = true;
                return;
            }
            Store<EntityStore> store = ref.getStore();
            LockpickEffects.lid(ref, store, boxAt == null ? null : new Vector3d(boxAt.x + 0.5, boxAt.y + 0.6, boxAt.z + 0.5));
            revealed = true;
            revealing = true;
            Player player = store.getComponent(ref, Player.getComponentType());
            if (isDismissed() || player == null || player.getPageManager().getCustomPage() != this) {
                return;
            }
            UICommandBuilder b = new UICommandBuilder();
            UIEventBuilder e = new UIEventBuilder();
            if (fill(ref, b, e, store)) {
                sendUpdate(b, e, false);
            }
        }, REVEAL_MS);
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
