package com.hexvane.aetherhaven.stables;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.plot.PlotCraftingPrefabPreviewClientMode;
import com.hexvane.aetherhaven.stables.mount.MountDesignCatalog;
import com.hexvane.aetherhaven.stables.mount.MountDesignPlan;
import com.hexvane.aetherhaven.stables.mount.MountStat;
import com.hexvane.aetherhaven.stables.mount.MountType;
import com.hexvane.aetherhaven.stables.mount.MountTypeCatalog;
import com.hexvane.aetherhaven.stables.mount.OwnedMountRecord;
import com.hexvane.aetherhaven.stables.mount.OwnedMountRegistry;
import com.hexvane.aetherhaven.time.GameTimeEpochs;
import com.hexvane.aetherhaven.ui.AetherhavenInteractiveCustomUIPage;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Wren's list of the rider's horses: each one with its coat, name and trained levels, a 3D preview of the one picked,
 * and buttons to make it the riding horse (the one the whistle calls), sell it back, or design another.
 */
public final class MountHerdPage extends AetherhavenInteractiveCustomUIPage<MountHerdPage.Data> {
    private static final String LANG = "aetherhaven_stables.herd.";
    private static final long[] PREVIEW_DELAYS_MS = {50L, 150L, 400L};

    private final AetherhavenPlugin plugin;
    @Nullable
    private final Ref<EntityStore> npcRef;
    private final MountType type;
    @Nullable
    private String selected;
    /** The horse whose Sell button has been pressed once; a second press sells it. */
    @Nullable
    private String confirmingSale;
    private boolean appended;
    private boolean spoofed;
    private int previewSerial;
    @Nullable
    private String previewed;

    private MountHerdPage(@Nonnull PlayerRef player, @Nonnull AetherhavenPlugin plugin, @Nullable Ref<EntityStore> npcRef, @Nonnull MountType type) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.plugin = plugin;
        this.npcRef = npcRef;
        this.type = type;
    }

    /** Opens the list for the player talking to {@code npcRef}. Call on the world thread. */
    public static void open(
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        if (!playerRef.isValid()) {
            return;
        }
        Player player = store.getComponent(playerRef, Player.getComponentType());
        PlayerRef recipient = store.getComponent(playerRef, PlayerRef.getComponentType());
        MountType horse = MountTypeCatalog.get(StablesPolicy.MOUNT_TYPE);
        if (player == null || recipient == null || horse == null) {
            return;
        }
        player.getPageManager().openCustomPage(playerRef, store, new MountHerdPage(recipient, plugin, npcRef, horse));
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder c, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store) {
        if (!appended) {
            c.append("Aetherhaven/MountHerdPage.ui");
            appended = true;
        }
        String lang = playerRef.getLanguage();
        List<OwnedMountRecord> herd = OwnedMountRegistry.list(playerRef.getUuid(), type.id());
        OwnedMountRecord chosen = pick(herd);
        selected = chosen == null ? null : chosen.id();
        long now = nowMinute(store);
        MountDesignPlan plan = MountDesignCatalog.plan(type);

        c.set("#Title.Text", text(lang, LANG + "title", "My Horses"));
        c.set("#HerdCount.Text", text(lang, LANG + "count", "{count} of {max} stalls")
            .replace("{count}", Integer.toString(herd.size())).replace("{max}", Integer.toString(type.maxOwned())));
        c.clear("#HorseRows");
        for (int i = 0; i < herd.size(); i++) {
            OwnedMountRecord horse = herd.get(i);
            String row = "#HorseRows[" + i + "]";
            c.append("#HorseRows", "Aetherhaven/MountHerdRow.ui");
            c.set(row + " #Name.Text", name(lang, horse));
            c.set(row + " #Stats.Text", stats(lang, horse));
            c.set(row + " #Tag.Text", horse.active()
                ? text(lang, LANG + "tag.riding", "Riding")
                : horse.isResting(now) ? text(lang, LANG + "tag.resting", "Resting") : "");
            c.set(row + " #Ring.Visible", horse.id().equals(selected));
            String coat = plan == null ? null : coat(plan, horse);
            if (coat != null) {
                c.setObject(row + " #Coat.Background", new PatchStyle().setColor(Value.of(coat)));
            }
            e.addEventBinding(CustomUIEventBindingType.Activating, row + " #Pick",
                new EventData().append("Action", "Select").append("Value", horse.id()), false);
        }

        c.set("#PreviewHint.Text", text(lang, "aetherhaven_stables.design.hint", "Drag to turn, scroll to zoom"));
        c.set("#NewHorseButton.Text", text(lang, LANG + "buyAnother", "Buy another horse ({gold} gold)")
            .replace("{gold}", Long.toString(type.priceGold())));
        c.set("#NewHorseButton.Disabled", herd.size() >= type.maxOwned() || plan == null);
        e.addEventBinding(CustomUIEventBindingType.Activating, "#NewHorseButton", new EventData().append("Action", "New"), false);
        if (chosen == null) {
            c.set("#ChosenName.Text", text(lang, LANG + "empty", "No horses yet"));
            c.set("#ChosenStats.Text", "");
            c.set("#ChosenState.Text", text(lang, LANG + "emptyHint", "Design one and Wren will lead it out."));
            c.set("#RideButton.Visible", false);
            c.set("#SellButton.Visible", false);
            return;
        }
        long price = StablesPolicy.sellPrice(type, chosen.levels());
        c.set("#ChosenName.Text", name(lang, chosen));
        c.set("#ChosenStats.Text", stats(lang, chosen));
        c.set("#ChosenState.Text", chosen.active()
            ? text(lang, LANG + "state.riding", "Your whistle calls this horse.")
            : chosen.isResting(now)
                ? text(lang, LANG + "state.resting", "Resting at the Stables until morning.")
                : text(lang, LANG + "state.stabled", "Waiting at the Stables."));
        c.set("#RideButton.Visible", true);
        c.set("#RideButton.Text", text(lang, LANG + "ride", "Ride this one"));
        c.set("#RideButton.Disabled", chosen.active());
        c.set("#SellButton.Visible", true);
        c.set("#SellButton.Text", (chosen.id().equals(confirmingSale)
            ? text(lang, LANG + "sellConfirm", "Press again to sell for {gold} gold")
            : text(lang, LANG + "sell", "Sell for {gold} gold")).replace("{gold}", Long.toString(price)));
        e.addEventBinding(CustomUIEventBindingType.Activating, "#RideButton", new EventData().append("Action", "Ride"), false);
        e.addEventBinding(CustomUIEventBindingType.Activating, "#SellButton", new EventData().append("Action", "Sell"), false);

        if (plan != null && !chosen.id().equals(previewed)) {
            previewed = chosen.id();
            schedulePreview(ref, store, plan, chosen);
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String action = data.action == null ? "" : data.action;
        switch (action) {
            case "Select" -> {
                if (data.value != null && !data.value.equals(selected)) {
                    selected = data.value;
                    confirmingSale = null;
                }
            }
            case "Ride" -> {
                confirmingSale = null;
                if (selected != null) {
                    StablesService.chooseMount(ref, store, type.id(), selected);
                }
            }
            case "Sell" -> {
                if (selected == null) {
                    return;
                }
                if (!selected.equals(confirmingSale)) {
                    confirmingSale = selected;
                } else {
                    confirmingSale = null;
                    if (StablesService.sellMount(plugin, ref, store, npcRef, type.id(), selected)) {
                        selected = null;
                        previewed = null;
                        MountDesignPreview.clear(playerRef);
                    }
                }
            }
            case "New" -> {
                MountDesignerPage.open(plugin, ref, store, npcRef);
                return;
            }
            default -> {
                return;
            }
        }
        if (isDismissed()) {
            return;
        }
        UICommandBuilder c = new UICommandBuilder();
        UIEventBuilder e = new UIEventBuilder();
        build(ref, c, e, store);
        sendUpdate(c, e, false);
    }

    /** The selected horse if it still exists, else the riding horse, else the first. */
    @Nullable
    private OwnedMountRecord pick(@Nonnull List<OwnedMountRecord> herd) {
        OwnedMountRecord riding = null;
        for (OwnedMountRecord horse : herd) {
            if (horse.id().equals(selected)) {
                return horse;
            }
            if (horse.active()) {
                riding = horse;
            }
        }
        return riding != null ? riding : herd.isEmpty() ? null : herd.getFirst();
    }

    private void schedulePreview(
        @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull MountDesignPlan plan, @Nonnull OwnedMountRecord horse
    ) {
        // A horse bought before the designer has no design and wears the plain horse; show that one.
        var model = horse.design() != null ? MountDesignCatalog.build(plan.resolve(horse.design()), 1f) : plainModel();
        int serial = ++previewSerial;
        World world = store.getExternalData().getWorld();
        Runnable attempt = () -> {
            if (serial != previewSerial || isDismissed() || !ref.isValid()) {
                return;
            }
            Player player = store.getComponent(ref, Player.getComponentType());
            if (player == null || player.getPageManager().getCustomPage() != this) {
                return;
            }
            // The client takes preview data only while it believes it is in Creative; the server's mode is unchanged.
            if (PlotCraftingPrefabPreviewClientMode.ensureClientCreativeForPreview(playerRef, player.getGameMode(), spoofed)) {
                spoofed = true;
            }
            MountDesignPreview.send(playerRef, model);
        };
        for (long delay : PREVIEW_DELAYS_MS) {
            plugin.scheduleOnWorld(world, attempt, delay);
        }
    }

    @Override
    public void onDismiss(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        previewSerial++;
        Player player = store.getComponent(ref, Player.getComponentType());
        if (player != null) {
            PlotCraftingPrefabPreviewClientMode.restoreClientGameMode(playerRef, player.getGameMode(), spoofed);
        }
        spoofed = false;
        MountDesignPreview.clear(playerRef);
        super.onDismiss(ref, store);
    }

    private static long nowMinute(@Nonnull Store<EntityStore> store) {
        return GameTimeEpochs.gameEpochMinute(store.getResource(WorldTimeResource.getResourceType()).getGameDateTime());
    }

    @Nullable
    private com.hypixel.hytale.server.core.asset.type.model.config.Model plainModel() {
        var asset = com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset.getAssetMap().getAsset(type.appearance());
        return asset == null ? null : com.hypixel.hytale.server.core.asset.type.model.config.Model.createUnitScaleModel(asset);
    }

    @Nullable
    private static String coat(@Nonnull MountDesignPlan plan, @Nonnull OwnedMountRecord horse) {
        if (horse.design() == null) {
            return null;
        }
        Map<String, String> picks = plan.resolve(horse.design()).picks();
        for (MountDesignPlan.Group group : plan.groups(picks)) {
            if (group.kind() != MountDesignPlan.Kind.COAT) {
                continue;
            }
            String picked = picks.get(group.id());
            for (MountDesignPlan.Option option : group.options()) {
                if (option.id().equals(picked)) {
                    return MountDesignCatalog.swatch(option);
                }
            }
        }
        return null;
    }

    @Nonnull
    private static String name(@Nullable String lang, @Nonnull OwnedMountRecord horse) {
        return text(lang, StablesService.nameKey(horse), "Horse");
    }

    @Nonnull
    private static String stats(@Nullable String lang, @Nonnull OwnedMountRecord horse) {
        return text(lang, LANG + "stats", "Speed {speed}  Jump {jump}  Health {health}")
            .replace("{speed}", Integer.toString(horse.level(MountStat.SPEED)))
            .replace("{jump}", Integer.toString(horse.level(MountStat.JUMP)))
            .replace("{health}", Integer.toString(horse.level(MountStat.HEALTH)));
    }

    @Nonnull
    private static String text(@Nullable String lang, @Nonnull String key, @Nonnull String fallback) {
        I18nModule i18n = I18nModule.get();
        String value = i18n == null ? null : i18n.getMessage(lang == null ? "en-US" : lang, key);
        if (value == null && i18n != null && lang != null && !"en-US".equals(lang)) {
            value = i18n.getMessage("en-US", key);
        }
        return value == null || value.isBlank() ? fallback : value;
    }

    public static final class Data {
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
            .append(new KeyedCodec<>("Value", Codec.STRING), (d, v) -> d.value = v, d -> d.value).add()
            .build();
        String action;
        String value;
    }
}
