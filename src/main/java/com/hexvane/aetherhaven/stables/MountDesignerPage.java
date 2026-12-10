package com.hexvane.aetherhaven.stables;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.plot.PlotCraftingPrefabPreviewClientMode;
import com.hexvane.aetherhaven.stables.mount.MountDesignCatalog;
import com.hexvane.aetherhaven.stables.mount.MountDesignPlan;
import com.hexvane.aetherhaven.stables.mount.MountType;
import com.hexvane.aetherhaven.stables.mount.MountTypeCatalog;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.AetherhavenInteractiveCustomUIPage;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Wren's Stable: the rider designs the mount they are buying. A 3D preview on the left, and on the right a row of tiles
 * for each part {@link MountDesignPlan} found (coat, mane, tack and their colours), so designs a pack adds appear by
 * themselves. More than one kind of mount shows tabs above the rows. Buy runs the sale with the chosen design, and
 * every copy of that mount wears it from then on.
 */
public final class MountDesignerPage extends AetherhavenInteractiveCustomUIPage<MountDesignerPage.Data> {
    private static final String LANG = "aetherhaven_stables.design.";
    private static final long[] PREVIEW_DELAYS_MS = {50L, 150L, 400L};

    private final AetherhavenPlugin plugin;
    @Nullable
    private final Ref<EntityStore> npcRef;
    private MountType type;
    private Map<String, String> picks = new LinkedHashMap<>();
    private boolean appended;
    private boolean spoofed;
    private int previewSerial;
    private boolean buying;

    private MountDesignerPage(@Nonnull PlayerRef player, @Nonnull AetherhavenPlugin plugin, @Nullable Ref<EntityStore> npcRef, @Nonnull MountType type) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.plugin = plugin;
        this.npcRef = npcRef;
        this.type = type;
    }

    /** True when a horse can be designed, so the sale should start at the designer. */
    public static boolean shouldOpen(@Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store) {
        MountType horse = MountTypeCatalog.get(StablesPolicy.MOUNT_TYPE);
        return playerRef.isValid() && horse != null && MountDesignCatalog.plan(horse) != null;
    }

    /** Opens the designer for the player talking to {@code npcRef}. Call on the world thread. */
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
        MountDesignerPage page = new MountDesignerPage(recipient, plugin, npcRef, horse);
        MountDesignPlan plan = MountDesignCatalog.plan(horse);
        if (plan != null) {
            page.picks = new LinkedHashMap<>(plan.random(ThreadLocalRandom.current()));
        }
        player.getPageManager().openCustomPage(playerRef, store, page);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder c, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store) {
        if (!appended) {
            c.append("Aetherhaven/MountDesignerPage.ui");
            appended = true;
        }
        MountDesignPlan plan = MountDesignCatalog.plan(type);
        String lang = playerRef.getLanguage();
        String mountName = text(lang, type.nameKey(), type.id());

        List<MountType> kinds = MountDesignCatalog.designable();
        c.clear("#KindTabs");
        c.set("#KindTabs.Visible", kinds.size() > 1);
        if (kinds.size() > 1) {
            for (int i = 0; i < kinds.size(); i++) {
                MountType kind = kinds.get(i);
                c.append("#KindTabs", "Aetherhaven/MountDesignKindTab.ui");
                c.set("#KindTabs[" + i + "].Text", text(lang, kind.nameKey(), kind.id()));
                c.set("#KindTabs[" + i + "].Disabled", kind.id().equals(type.id()));
                e.addEventBinding(CustomUIEventBindingType.Activating, "#KindTabs[" + i + "]",
                    new EventData().append("Action", "Kind").append("Value", kind.id()), false);
            }
        }

        c.set("#MountName.Text", mountName);
        c.clear("#Sections");
        if (plan != null) {
            picks = new LinkedHashMap<>(plan.resolve(picks).picks());
            List<MountDesignPlan.Group> groups = plan.groups(picks);
            for (int g = 0; g < groups.size(); g++) {
                MountDesignPlan.Group group = groups.get(g);
                String section = "#Sections[" + g + "]";
                c.append("#Sections", "Aetherhaven/MountDesignSection.ui");
                c.set(section + " #Heading.Text", heading(lang, group));
                String picked = picks.get(group.id());
                List<MountDesignPlan.Option> options = group.options();
                for (int o = 0; o < options.size(); o++) {
                    MountDesignPlan.Option option = options.get(o);
                    String tile = section + " #Tiles[" + o + "]";
                    c.append(section + " #Tiles", "Aetherhaven/MountDesignTile.ui");
                    c.set(tile + " #Name.Text", optionName(lang, group, option));
                    c.set(tile + " #Ring.Visible", option.id().equals(picked));
                    String colour = MountDesignCatalog.swatch(option);
                    if (colour != null) {
                        c.setObject(tile + " #Swatch.Background", new PatchStyle().setColor(Value.of(colour)));
                    } else {
                        c.set(tile + " #Swatch.Visible", false);
                        c.set(tile + " #Word.Text", option.none()
                            ? text(lang, LANG + "noneTile", "NONE")
                            : initials(optionName(lang, group, option)));
                    }
                    e.addEventBinding(CustomUIEventBindingType.Activating, tile + " #Pick",
                        new EventData().append("Action", "Pick").append("Group", group.id()).append("Value", option.id()), false);
                }
            }
        }

        long price = type.priceGold();
        long funds = funds(ref, store);
        c.set("#PriceLine.Text", text(lang, LANG + "price", "{gold} gold").replace("{gold}", Long.toString(price)));
        c.set("#FundsLine.Text", text(lang, LANG + "funds", "You carry {gold} gold").replace("{gold}", Long.toString(funds)));
        c.set("#RandomButton.Text", text(lang, LANG + "random", "Surprise me"));
        c.set("#BuyButton.Text", text(lang, LANG + "buy", "Buy this {mount}").replace("{mount}", mountName.toLowerCase(Locale.ROOT)));
        c.set("#BuyButton.Disabled", plan == null || funds < price || buying);
        c.set("#PreviewHint.Text", text(lang, LANG + "hint", "Drag to turn, scroll to zoom"));
        e.addEventBinding(CustomUIEventBindingType.Activating, "#RandomButton", new EventData().append("Action", "Random"), false);
        e.addEventBinding(CustomUIEventBindingType.Activating, "#BuyButton", new EventData().append("Action", "Buy"), false);

        schedulePreview(ref, store);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String action = data.action == null ? "" : data.action;
        MountDesignPlan plan = MountDesignCatalog.plan(type);
        switch (action) {
            case "Pick" -> {
                if (data.group != null && data.value != null) {
                    picks.put(data.group, data.value);
                }
            }
            case "Random" -> {
                if (plan != null) {
                    picks = new LinkedHashMap<>(plan.random(ThreadLocalRandom.current()));
                }
            }
            case "Kind" -> {
                MountType kind = data.value == null ? null : MountTypeCatalog.get(data.value);
                MountDesignPlan kindPlan = kind == null ? null : MountDesignCatalog.plan(kind);
                if (kindPlan != null && !kind.id().equals(type.id())) {
                    type = kind;
                    picks = new LinkedHashMap<>(kindPlan.random(ThreadLocalRandom.current()));
                }
            }
            case "Buy" -> {
                if (plan == null || buying) {
                    return;
                }
                buying = true;
                Map<String, String> design = new LinkedHashMap<>(plan.resolve(picks).picks());
                String typeId = type.id();
                World world = store.getExternalData().getWorld();
                world.execute(() -> {
                    if (isDismissed() || !ref.isValid()) {
                        return;
                    }
                    boolean bought = StablesService.buyMount(plugin, ref, store, npcRef, typeId, design);
                    buying = false;
                    if (bought) {
                        close();
                    } else {
                        refresh(ref, store);
                    }
                });
                return;
            }
            default -> {
                return;
            }
        }
        refresh(ref, store);
    }

    private void refresh(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        if (isDismissed()) {
            return;
        }
        UICommandBuilder c = new UICommandBuilder();
        UIEventBuilder e = new UIEventBuilder();
        build(ref, c, e, store);
        sendUpdate(c, e, false);
    }

    /** Sends the preview once the page has mounted its preview element; later sends replace earlier ones. */
    private void schedulePreview(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        MountDesignPlan plan = MountDesignCatalog.plan(type);
        if (plan == null) {
            return;
        }
        var model = MountDesignCatalog.build(plan.resolve(picks), 1f);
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

    /** Gold the rider can spend here: their purse, and the treasury when they may draw on it. */
    private long funds(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        CombinedItemContainer inventory = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
        if (inventory == null) {
            return 0L;
        }
        TownRecord town = town(store);
        UUID player = playerRef.getUuid();
        boolean treasury = town != null && player != null && town.playerCanSpendTreasuryGold(player);
        return GoldCoinPayment.totalAvailable(town, inventory, treasury);
    }

    @Nullable
    private TownRecord town(@Nonnull Store<EntityStore> store) {
        if (npcRef == null || !npcRef.isValid()) {
            return null;
        }
        TownVillagerBinding binding = store.getComponent(npcRef, TownVillagerBinding.getComponentType());
        if (binding == null || binding.getTownId() == null) {
            return null;
        }
        return AetherhavenWorldRegistries.getOrCreateTownManager(store.getExternalData().getWorld(), plugin).getTown(binding.getTownId());
    }

    @Nonnull
    private static String heading(@Nullable String lang, @Nonnull MountDesignPlan.Group group) {
        String name = text(lang, LANG + "group." + group.name(), pretty(group.name()));
        if (group.kind() == MountDesignPlan.Kind.COLOUR) {
            return text(lang, LANG + "colourOf", "{part} colour").replace("{part}", name);
        }
        return name;
    }

    @Nonnull
    private static String optionName(@Nullable String lang, @Nonnull MountDesignPlan.Group group, @Nonnull MountDesignPlan.Option option) {
        if (option.none()) {
            return text(lang, LANG + "none", "None");
        }
        if (group.kind() == MountDesignPlan.Kind.EXTRA) {
            return text(lang, LANG + "group." + option.name(), pretty(option.name()));
        }
        return text(lang, LANG + "option." + option.name(), pretty(option.name()));
    }

    /** A translation, or {@code fallback} when no pack has one: so names from other packs still read. */
    @Nonnull
    private static String text(@Nullable String lang, @Nonnull String key, @Nonnull String fallback) {
        I18nModule i18n = I18nModule.get();
        String value = i18n == null ? null : i18n.getMessage(lang == null ? "en-US" : lang, key);
        if (value == null && i18n != null && lang != null && !"en-US".equals(lang)) {
            value = i18n.getMessage("en-US", key);
        }
        return value == null || value.isBlank() ? fallback : value;
    }

    /** {@code Horse_Tamed} reads "Horse Tamed", {@code darkBay} reads "Dark Bay". */
    @Nonnull
    static String pretty(@Nonnull String raw) {
        String spaced = raw.replace('_', ' ').replace('-', ' ').replaceAll("([a-z])([A-Z])", "$1 $2").trim();
        StringBuilder out = new StringBuilder();
        for (String word : spaced.split("\\s+")) {
            if (word.isEmpty()) {
                continue;
            }
            if (!out.isEmpty()) {
                out.append(' ');
            }
            out.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return out.isEmpty() ? raw : out.toString();
    }

    @Nonnull
    private static String initials(@Nonnull String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        return upper.length() <= 6 ? upper : upper.substring(0, 6);
    }

    public static final class Data {
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
            .append(new KeyedCodec<>("Group", Codec.STRING), (d, v) -> d.group = v, d -> d.group).add()
            .append(new KeyedCodec<>("Value", Codec.STRING), (d, v) -> d.value = v, d -> d.value).add()
            .build();
        String action;
        String group;
        String value;
    }
}
