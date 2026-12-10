package com.hexvane.aetherhaven.ui;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.hud.AetherhavenCalendar;
import com.hexvane.aetherhaven.hud.AetherhavenCalendar.Season;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Last opened tab in the Town Journal UI, persisted on the player entity. */
public final class PlayerTownJournalState implements Component<EntityStore> {
    public static final int MAX_PINNED_QUESTS = 3;

    public enum JournalTab {
        TOWN,
        GUIDE,
        QUESTS,
        WORK,
        BILLS,
        OUTPOSTS,
        SETTINGS;

        @Nonnull
        public static JournalTab fromPersisted(@Nullable String s) {
            if (s == null || s.isBlank()) {
                return QUESTS;
            }
            return switch (s.trim().toUpperCase()) {
                case "TOWN" -> TOWN;
                case "GUIDE" -> GUIDE;
                case "WORK" -> WORK;
                case "BILLS" -> BILLS;
                case "OUTPOSTS" -> OUTPOSTS;
                case "SETTINGS" -> SETTINGS;
                default -> QUESTS;
            };
        }

        @Nonnull
        public String persisted() {
            return name();
        }
    }

    public enum SettingsSubTab {
        PERSONAL,
        SERVER;

        @Nonnull
        public static SettingsSubTab fromPersisted(@Nullable String s) {
            if (s == null || s.isBlank()) {
                return PERSONAL;
            }
            return switch (s.trim().toUpperCase()) {
                case "SERVER" -> SERVER;
                default -> PERSONAL;
            };
        }

        @Nonnull
        public String persisted() {
            return name();
        }
    }

    @Nonnull
    public static final BuilderCodec<PlayerTownJournalState> CODEC =
        BuilderCodec.builder(PlayerTownJournalState.class, PlayerTownJournalState::new)
            .append(
                new KeyedCodec<>("LastTab", Codec.STRING),
                (c, v) -> c.lastTab = JournalTab.fromPersisted(v),
                c -> c.lastTab.persisted())
            .add()
            .append(
                new KeyedCodec<>("ShowTownBordersOnMap", Codec.BOOLEAN),
                (c, v) -> {
                    if (v != null) {
                        c.showTownBordersOnMap = v;
                    }
                },
                c -> c.showTownBordersOnMap)
            .add()
            .append(
                new KeyedCodec<>("LastSettingsSubTab", Codec.STRING),
                (c, v) -> c.lastSettingsSubTab = SettingsSubTab.fromPersisted(v),
                c -> c.lastSettingsSubTab.persisted())
            .add()
            .append(
                new KeyedCodec<>("RtsPickFovOverride", Codec.FLOAT),
                (c, v) -> {
                    if (v != null) {
                        c.rtsPickFovOverride = v;
                    }
                },
                c -> c.rtsPickFovOverride)
            .add()
            .append(
                new KeyedCodec<>("RtsPickAspectOverride", Codec.FLOAT),
                (c, v) -> {
                    if (v != null) {
                        c.rtsPickAspectOverride = v;
                    }
                },
                c -> c.rtsPickAspectOverride)
            .add()
            .append(new KeyedCodec<>("HudShowTime", Codec.BOOLEAN), (c, v) -> c.hudShowTime = valueOr(v, true), c -> c.hudShowTime)
            .add()
            .append(new KeyedCodec<>("HudEnabled", Codec.BOOLEAN), (c, v) -> c.hudEnabled = valueOr(v, true), c -> c.hudEnabled)
            .add()
            .append(new KeyedCodec<>("UseEnglishTranslations", Codec.BOOLEAN),
                (c, v) -> c.useEnglishTranslations = valueOr(v, false), c -> c.useEnglishTranslations)
            .add()
            .append(
                new KeyedCodec<>("HudBackgroundOpacity", Codec.FLOAT),
                (c, v) -> c.hudBackgroundOpacity = clampOpacity(v != null ? v : 0f),
                c -> c.hudBackgroundOpacity
            )
            .add()
            .append(new KeyedCodec<>("HudShowDate", Codec.BOOLEAN), (c, v) -> c.hudShowDate = valueOr(v, true), c -> c.hudShowDate)
            .add()
            .append(new KeyedCodec<>("HudShowGold", Codec.BOOLEAN), (c, v) -> c.hudShowGold = valueOr(v, true), c -> c.hudShowGold)
            .add()
            .append(new KeyedCodec<>("HudGoldAuto", Codec.BOOLEAN), (c, v) -> c.hudGoldAuto = valueOr(v, false), c -> c.hudGoldAuto)
            .add()
            .append(new KeyedCodec<>("HudShowQuests", Codec.BOOLEAN), (c, v) -> c.hudShowQuests = valueOr(v, true), c -> c.hudShowQuests)
            .add()
            .append(new KeyedCodec<>("HudStatusPlacement", Codec.STRING), (c, v) -> c.hudStatusPlacement = placement(v, "TOP_RIGHT"), c -> c.hudStatusPlacement)
            .add()
            .append(new KeyedCodec<>("HudStatusX", Codec.INTEGER), (c, v) -> c.hudStatusX = offset(v, 0), c -> c.hudStatusX)
            .add()
            .append(new KeyedCodec<>("HudStatusY", Codec.INTEGER), (c, v) -> c.hudStatusY = offset(v, 0), c -> c.hudStatusY)
            .add()
            .append(new KeyedCodec<>("HudQuestPlacement", Codec.STRING), (c, v) -> c.hudQuestPlacement = placement(v, "TOP_RIGHT"), c -> c.hudQuestPlacement)
            .add()
            .append(new KeyedCodec<>("HudQuestX", Codec.INTEGER), (c, v) -> c.hudQuestX = offset(v, 0), c -> c.hudQuestX)
            .add()
            .append(new KeyedCodec<>("HudQuestY", Codec.INTEGER), (c, v) -> c.hudQuestY = questYOffset(v, c.hudQuestPlacement), c -> c.hudQuestY)
            .add()
            .append(new KeyedCodec<>("HudPinnedQuests", Codec.STRING), (c, v) -> c.decodePinnedQuests(v), PlayerTownJournalState::encodePinnedQuests)
            .add()
            .append(
                new KeyedCodec<>("HudAutoPinnedQuests", Codec.STRING),
                (c, v) -> c.decodeAutoPinnedQuests(v),
                c -> c.hudAutoPinnedQuests.isEmpty() ? null : String.join("\n", c.hudAutoPinnedQuests))
            .add()
            .append(
                new KeyedCodec<>("DialogueSpeechEnabled", Codec.BOOLEAN),
                (c, v) -> c.dialogueSpeechEnabled = valueOr(v, true),
                c -> c.dialogueSpeechEnabled
            )
            .add()
            .append(
                new KeyedCodec<>("DialogueSpeechVolumePercent", Codec.INTEGER),
                (c, v) -> c.dialogueSpeechVolumePercent = clampSpeechVolume(v != null ? v : 70),
                c -> c.dialogueSpeechVolumePercent
            )
            .add()
            .append(new KeyedCodec<>("VillagerSpeechVolumePercent", Codec.INTEGER),
                (c, v) -> c.setVillagerSpeechVolumePercent(v == null ? 70 : v), c -> c.villagerSpeechVolumePercent)
            .add()
            .append(new KeyedCodec<>("VillagerChatterFrequencyPercent", Codec.INTEGER),
                (c, v) -> c.setVillagerChatterFrequencyPercent(v == null ? 100 : v), c -> c.villagerChatterFrequencyPercent)
            .add()
            .append(
                new KeyedCodec<>("ActiveTownId", Codec.STRING),
                (c, v) -> c.activeTownId = v != null ? v.trim() : "",
                c -> c.activeTownId.isEmpty() ? null : c.activeTownId
            )
            .add()
            .append(new KeyedCodec<>("ToolKeyPrimary", Codec.STRING), (c, v) -> c.toolKeyPrimary = trimOrEmpty(v), c -> emptyOrNull(c.toolKeyPrimary))
            .add()
            .append(new KeyedCodec<>("ToolKeySecondary", Codec.STRING), (c, v) -> c.toolKeySecondary = trimOrEmpty(v), c -> emptyOrNull(c.toolKeySecondary))
            .add()
            .append(new KeyedCodec<>("ToolKeyUse", Codec.STRING), (c, v) -> c.toolKeyUse = trimOrEmpty(v), c -> emptyOrNull(c.toolKeyUse))
            .add()
            .append(new KeyedCodec<>("ToolKeyAbility1", Codec.STRING), (c, v) -> c.toolKeyAbility1 = trimOrEmpty(v), c -> emptyOrNull(c.toolKeyAbility1))
            .add()
            .append(new KeyedCodec<>("ToolKeyAbility2", Codec.STRING), (c, v) -> c.toolKeyAbility2 = trimOrEmpty(v), c -> emptyOrNull(c.toolKeyAbility2))
            .add()
            .append(new KeyedCodec<>("ToolKeyAbility3", Codec.STRING), (c, v) -> c.toolKeyAbility3 = trimOrEmpty(v), c -> emptyOrNull(c.toolKeyAbility3))
            .add()
            .append(new KeyedCodec<>("ToolKeyEscape", Codec.STRING), (c, v) -> c.toolKeyEscape = trimOrEmpty(v), c -> emptyOrNull(c.toolKeyEscape))
            .add()
            .append(new KeyedCodec<>("ToolKeyShift", Codec.STRING), (c, v) -> c.toolKeyShift = trimOrEmpty(v), c -> emptyOrNull(c.toolKeyShift))
            .add()
            .append(new KeyedCodec<>("ToolKeyCtrl", Codec.STRING), (c, v) -> c.toolKeyCtrl = trimOrEmpty(v), c -> emptyOrNull(c.toolKeyCtrl))
            .add()
            .append(new KeyedCodec<>("ToolKeySpace", Codec.STRING), (c, v) -> c.toolKeySpace = trimOrEmpty(v), c -> emptyOrNull(c.toolKeySpace))
            .add()
            .append(new KeyedCodec<>("ToolKeyMovement", Codec.STRING), (c, v) -> c.toolKeyMovement = trimOrEmpty(v), c -> emptyOrNull(c.toolKeyMovement))
            .add()
            .append(
                new KeyedCodec<>("IntroQuestPromptHandled", Codec.BOOLEAN),
                (c, v) -> c.introQuestPromptHandled = valueOr(v, false),
                c -> c.introQuestPromptHandled)
            .add()
            .append(
                new KeyedCodec<>("BirthdaySeason", Codec.STRING),
                (c, v) -> c.birthdaySeason = trimOrEmpty(v),
                c -> emptyOrNull(c.birthdaySeason)
            )
            .add()
            .append(
                new KeyedCodec<>("BirthdayDay", Codec.INTEGER),
                (c, v) -> c.birthdayDay = v != null ? v : 0,
                c -> c.birthdayDay > 0 ? c.birthdayDay : null
            )
            .add()
            .append(
                new KeyedCodec<>("BirthdayGiftYear", Codec.LONG),
                (c, v) -> c.birthdayGiftYear = v != null ? v : 0L,
                c -> c.birthdayGiftYear > 0L ? c.birthdayGiftYear : null
            )
            .add()
            .append(
                new KeyedCodec<>("BirthdayGiftedVillagerUuids", Codec.STRING),
                (c, v) -> c.decodeBirthdayGifted(v),
                PlayerTownJournalState::encodeBirthdayGifted
            )
            .add()
            .build();

    @Nullable
    private static volatile ComponentType<EntityStore, PlayerTownJournalState> componentType;

    public static void register(@Nonnull ComponentRegistryProxy<EntityStore> registry) {
        componentType =
            registry.registerComponent(PlayerTownJournalState.class, "AetherhavenPlayerTownJournalState", PlayerTownJournalState.CODEC);
    }

    @Nonnull
    public static ComponentType<EntityStore, PlayerTownJournalState> getComponentType() {
        ComponentType<EntityStore, PlayerTownJournalState> t = componentType;
        if (t == null) {
            throw new IllegalStateException("PlayerTownJournalState not registered");
        }
        return t;
    }

    @Nonnull
    private JournalTab lastTab = JournalTab.QUESTS;

    private boolean showTownBordersOnMap = true;

    @Nonnull
    private SettingsSubTab lastSettingsSubTab = SettingsSubTab.PERSONAL;

    /** {@code <= 0} means use {@link AetherhavenConstants} default. */
    private float rtsPickFovOverride;

    private float rtsPickAspectOverride;

    private boolean hudShowTime = true;
    private boolean hudEnabled = true;
    private boolean useEnglishTranslations;
    private float hudBackgroundOpacity;
    private boolean hudShowDate = true;
    private boolean hudShowGold = true;
    /** With hudShowGold on: true = the coin row only comes up at shops and other gold screens ("Show total gold": Auto). */
    private boolean hudGoldAuto;
    private boolean hudShowQuests = true;
    @Nonnull
    private String hudStatusPlacement = "TOP_RIGHT";
    private int hudStatusX;
    private int hudStatusY;
    @Nonnull
    private String hudQuestPlacement = "TOP_RIGHT";
    private int hudQuestX;
    private int hudQuestY = 164;
    @Nonnull
    private final List<String> hudPinnedQuests = new ArrayList<>();
    /** Quests the game has already pinned for this player once, as town id and quest id. They are not pinned again. */
    @Nonnull
    private final List<String> hudAutoPinnedQuests = new ArrayList<>();

    private boolean dialogueSpeechEnabled = true;
    /** 0–100; default 70. */
    private int dialogueSpeechVolumePercent = 70;
    private int villagerSpeechVolumePercent = 70;
    private int villagerChatterFrequencyPercent = 100;
    private transient String lastDialogueClip;
    private final transient java.util.Map<UUID, Long> ambientSpeechHeard = new java.util.HashMap<>();
    private transient long nextAmbientSpeechMs;
    private transient long nextAmbientSpeechCleanupMs;

    @Nonnull
    private String activeTownId = "";

    @Nonnull
    private String toolKeyPrimary = "";
    @Nonnull
    private String toolKeySecondary = "";
    @Nonnull
    private String toolKeyUse = "";
    @Nonnull
    private String toolKeyAbility1 = "";
    @Nonnull
    private String toolKeyAbility2 = "";
    @Nonnull
    private String toolKeyAbility3 = "";
    @Nonnull
    private String toolKeyEscape = "";
    @Nonnull
    private String toolKeyShift = "";
    @Nonnull
    private String toolKeyCtrl = "";
    @Nonnull
    private String toolKeySpace = "";
    @Nonnull
    private String toolKeyMovement = "";

    private boolean introQuestPromptHandled;

    @Nonnull
    private String birthdaySeason = "";
    private int birthdayDay;
    private long birthdayGiftYear;
    @Nonnull
    private final LinkedHashSet<UUID> birthdayGiftedVillagerUuids = new LinkedHashSet<>();

    public PlayerTownJournalState() {}

    @Nonnull
    @Override
    public Component<EntityStore> clone() {
        PlayerTownJournalState c = new PlayerTownJournalState();
        c.lastTab = lastTab;
        c.showTownBordersOnMap = showTownBordersOnMap;
        c.lastSettingsSubTab = lastSettingsSubTab;
        c.rtsPickFovOverride = rtsPickFovOverride;
        c.rtsPickAspectOverride = rtsPickAspectOverride;
        c.hudShowTime = hudShowTime;
        c.hudEnabled = hudEnabled;
        c.useEnglishTranslations = useEnglishTranslations;
        c.hudBackgroundOpacity = hudBackgroundOpacity;
        c.hudShowDate = hudShowDate;
        c.hudShowGold = hudShowGold;
        c.hudGoldAuto = hudGoldAuto;
        c.hudShowQuests = hudShowQuests;
        c.hudStatusPlacement = hudStatusPlacement;
        c.hudStatusX = hudStatusX;
        c.hudStatusY = hudStatusY;
        c.hudQuestPlacement = hudQuestPlacement;
        c.hudQuestX = hudQuestX;
        c.hudQuestY = hudQuestY;
        c.hudPinnedQuests.addAll(hudPinnedQuests);
        c.hudAutoPinnedQuests.addAll(hudAutoPinnedQuests);
        c.dialogueSpeechEnabled = dialogueSpeechEnabled;
        c.dialogueSpeechVolumePercent = dialogueSpeechVolumePercent;
        c.villagerSpeechVolumePercent = villagerSpeechVolumePercent;
        c.villagerChatterFrequencyPercent = villagerChatterFrequencyPercent;
        c.lastDialogueClip = lastDialogueClip;
        c.ambientSpeechHeard.putAll(ambientSpeechHeard);
        c.nextAmbientSpeechMs = nextAmbientSpeechMs;
        c.nextAmbientSpeechCleanupMs = nextAmbientSpeechCleanupMs;
        c.activeTownId = activeTownId;
        c.toolKeyPrimary = toolKeyPrimary;
        c.toolKeySecondary = toolKeySecondary;
        c.toolKeyUse = toolKeyUse;
        c.toolKeyAbility1 = toolKeyAbility1;
        c.toolKeyAbility2 = toolKeyAbility2;
        c.toolKeyAbility3 = toolKeyAbility3;
        c.toolKeyEscape = toolKeyEscape;
        c.toolKeyShift = toolKeyShift;
        c.toolKeyCtrl = toolKeyCtrl;
        c.toolKeySpace = toolKeySpace;
        c.toolKeyMovement = toolKeyMovement;
        c.introQuestPromptHandled = introQuestPromptHandled;
        c.birthdaySeason = birthdaySeason;
        c.birthdayDay = birthdayDay;
        c.birthdayGiftYear = birthdayGiftYear;
        c.birthdayGiftedVillagerUuids.addAll(birthdayGiftedVillagerUuids);
        return c;
    }

    @Nullable
    public UUID getActiveTownId() {
        if (activeTownId.isEmpty()) {
            return null;
        }
        try {
            return UUID.fromString(activeTownId);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public void setActiveTownId(@Nullable UUID townId) {
        activeTownId = townId != null ? townId.toString() : "";
    }

    public void clearActiveTownId() {
        activeTownId = "";
    }

    public boolean isActiveTownValid(@Nonnull TownManager tm, @Nonnull UUID playerUuid) {
        UUID id = getActiveTownId();
        if (id == null) {
            return false;
        }
        TownRecord t = tm.getTown(id);
        return t != null && t.hasMemberOrOwner(playerUuid);
    }

    @Nonnull
    public JournalTab getLastTab() {
        return lastTab;
    }

    public void setLastTab(@Nonnull JournalTab tab) {
        this.lastTab = tab;
    }

    public boolean isShowTownBordersOnMap() {
        return showTownBordersOnMap;
    }

    public void setShowTownBordersOnMap(boolean showTownBordersOnMap) {
        this.showTownBordersOnMap = showTownBordersOnMap;
    }

    @Nonnull
    public SettingsSubTab getLastSettingsSubTab() {
        return lastSettingsSubTab;
    }

    public void setLastSettingsSubTab(@Nonnull SettingsSubTab lastSettingsSubTab) {
        this.lastSettingsSubTab = lastSettingsSubTab;
    }

    public void clearRtsPickOverrides() {
        rtsPickFovOverride = 0f;
        rtsPickAspectOverride = 0f;
    }

    public void setRtsPickOverrides(float verticalFovDeg, float aspectRatio) {
        rtsPickFovOverride = verticalFovDeg;
        rtsPickAspectOverride = aspectRatio;
    }

    public float effectiveRtsPickVerticalFovDeg() {
        return rtsPickFovOverride > 0f ? rtsPickFovOverride : AetherhavenConstants.RTS_COMMAND_PICK_VERTICAL_FOV_DEG;
    }

    public float effectiveRtsPickAspectRatio() {
        return rtsPickAspectOverride > 0f ? rtsPickAspectOverride : AetherhavenConstants.RTS_COMMAND_PICK_ASPECT_RATIO;
    }

    public boolean isHudShowTime() {
        return hudShowTime;
    }

    public boolean isHudEnabled() {
        return hudEnabled;
    }

    public boolean isUseEnglishTranslations() { return useEnglishTranslations; }
    public void setUseEnglishTranslations(boolean enabled) { useEnglishTranslations = enabled; }

    public void setHudEnabled(boolean hudEnabled) {
        this.hudEnabled = hudEnabled;
    }

    public float getHudBackgroundOpacity() {
        return hudBackgroundOpacity;
    }

    public void setHudBackgroundOpacity(float hudBackgroundOpacity) {
        this.hudBackgroundOpacity = clampOpacity(hudBackgroundOpacity);
    }

    public boolean isHudShowDate() {
        return hudShowDate;
    }

    public boolean isHudShowGold() {
        return hudShowGold;
    }

    public boolean isHudGoldAuto() {
        return hudGoldAuto;
    }

    public void setHudGoldAuto(boolean auto) {
        hudGoldAuto = auto;
    }

    public boolean isHudShowQuests() {
        return hudShowQuests;
    }

    @Nonnull
    public String getHudStatusPlacement() {
        return hudStatusPlacement;
    }

    public int getHudStatusX() {
        return hudStatusX;
    }

    public int getHudStatusY() {
        return hudStatusY;
    }

    @Nonnull
    public String getHudQuestPlacement() {
        return hudQuestPlacement;
    }

    public int getHudQuestX() {
        return hudQuestX;
    }

    public int getHudQuestY() {
        return hudQuestY;
    }

    public void setHudPreferences(
        boolean showTime,
        boolean showDate,
        boolean showGold,
        boolean showQuests,
        @Nullable String statusPlacement,
        int statusX,
        int statusY,
        @Nullable String questPlacement,
        int questX,
        int questY
    ) {
        hudShowTime = showTime;
        hudShowDate = showDate;
        hudShowGold = showGold;
        hudShowQuests = showQuests;
        hudStatusPlacement = placement(statusPlacement, "TOP_RIGHT");
        hudStatusX = offset(statusX, 0);
        hudStatusY = offset(statusY, 0);
        hudQuestPlacement = placement(questPlacement, "TOP_RIGHT");
        hudQuestX = offset(questX, 0);
        hudQuestY = questYOffset(questY, hudQuestPlacement);
    }

    public void resetHudPreferences() {
        setHudPreferences(true, true, true, true, "TOP_RIGHT", 0, 0, "TOP_RIGHT", 0, 164);
        hudGoldAuto = false;
        hudBackgroundOpacity = 0f;
        dialogueSpeechEnabled = true;
        dialogueSpeechVolumePercent = 70;
        villagerSpeechVolumePercent = 70;
        villagerChatterFrequencyPercent = 100;
        ambientSpeechHeard.clear();
        nextAmbientSpeechMs = 0;
        nextAmbientSpeechCleanupMs = 0;
    }

    public boolean isDialogueSpeechEnabled() {
        return dialogueSpeechEnabled;
    }

    public int getVillagerSpeechVolumePercent() { return villagerSpeechVolumePercent; }
    public void setVillagerSpeechVolumePercent(int value) { villagerSpeechVolumePercent = clampSpeechVolume(value); }
    public int getVillagerChatterFrequencyPercent() { return villagerChatterFrequencyPercent; }
    public void setVillagerChatterFrequencyPercent(int value) { villagerChatterFrequencyPercent = Math.max(0, Math.min(200, value)); }
    public String getLastDialogueClip() { return lastDialogueClip; }
    public void setLastDialogueClip(String clip) { lastDialogueClip = clip; }

    public boolean tryAmbientSpeech(UUID villager, long now) {
        return tryAmbientSpeech(villager, now, 0);
    }

    /** One ambient recording at a time per listener, in addition to each villager's cooldown. */
    public boolean tryAmbientSpeech(UUID villager, long now, long audioMs) {
        if (villagerSpeechVolumePercent == 0 || villagerChatterFrequencyPercent == 0 || now < nextAmbientSpeechMs) return false;
        long interval = 12_000L * 100 / villagerChatterFrequencyPercent;
        Long last = ambientSpeechHeard.get(villager);
        if (last != null && now - last < interval) return false;
        if (now >= nextAmbientSpeechCleanupMs) {
            // Retain enough history even if the user reduces frequency to 1% later.
            ambientSpeechHeard.entrySet().removeIf(e -> now - e.getValue() > 1_200_000L);
            nextAmbientSpeechCleanupMs = now + 30_000;
        }
        ambientSpeechHeard.put(villager, now);
        nextAmbientSpeechMs = now + Math.max(audioMs, interval / 4);
        return true;
    }

    public void setDialogueSpeechEnabled(boolean dialogueSpeechEnabled) {
        this.dialogueSpeechEnabled = dialogueSpeechEnabled;
    }

    public int getDialogueSpeechVolumePercent() {
        return dialogueSpeechVolumePercent;
    }

    public void setDialogueSpeechVolumePercent(int percent) {
        dialogueSpeechVolumePercent = clampSpeechVolume(percent);
    }

    /** Linear gain 0..1 for SoundUtil volumeModifier. */
    public float getDialogueSpeechVolumeLinear() {
        return dialogueSpeechVolumePercent / 100f;
    }

    public void setDialogueSpeechPreferences(boolean enabled, int volumePercent) {
        dialogueSpeechEnabled = enabled;
        dialogueSpeechVolumePercent = clampSpeechVolume(volumePercent);
    }

    public boolean isIntroQuestPromptHandled() {
        return introQuestPromptHandled;
    }

    public void setIntroQuestPromptHandled(boolean handled) {
        introQuestPromptHandled = handled;
    }

    public boolean hasBirthday() {
        return AetherhavenCalendar.parseSeason(birthdaySeason) != null
            && birthdayDay >= 1
            && birthdayDay <= AetherhavenCalendar.DAYS_PER_SEASON;
    }

    @Nullable
    public Season getBirthdaySeason() {
        return AetherhavenCalendar.parseSeason(birthdaySeason);
    }

    public int getBirthdayDay() {
        return birthdayDay;
    }

    public boolean matchesBirthday(@Nonnull Season season, int dayOfSeason) {
        Season stored = getBirthdaySeason();
        return stored == season && birthdayDay == dayOfSeason;
    }

    public void setBirthday(@Nonnull Season season, int dayOfSeason) {
        if (dayOfSeason < 1 || dayOfSeason > AetherhavenCalendar.DAYS_PER_SEASON) {
            return;
        }
        birthdaySeason = season.name();
        birthdayDay = dayOfSeason;
    }

    public long getBirthdayGiftYear() {
        return birthdayGiftYear;
    }

    @Nonnull
    public Set<UUID> getBirthdayGiftedVillagerUuids() {
        return Collections.unmodifiableSet(birthdayGiftedVillagerUuids);
    }

    public void markBirthdayGifted(@Nonnull UUID villagerUuid, long year) {
        if (year != birthdayGiftYear) {
            birthdayGiftYear = year;
            birthdayGiftedVillagerUuids.clear();
        }
        birthdayGiftedVillagerUuids.add(villagerUuid);
    }

    private void decodeBirthdayGifted(@Nullable String encoded) {
        birthdayGiftedVillagerUuids.clear();
        if (encoded == null || encoded.isBlank()) {
            return;
        }
        for (String line : encoded.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                birthdayGiftedVillagerUuids.add(UUID.fromString(trimmed));
            } catch (IllegalArgumentException ignored) {
                // Skip leftover junk from older saves.
            }
        }
    }

    @Nonnull
    private String encodeBirthdayGifted() {
        if (birthdayGiftedVillagerUuids.isEmpty()) {
            return "";
        }
        List<String> lines = new ArrayList<>();
        for (UUID id : birthdayGiftedVillagerUuids) {
            lines.add(id.toString());
        }
        return String.join("\n", lines);
    }

    @Nonnull
    public List<String> getPinnedQuestIds() {
        return Collections.unmodifiableList(hudPinnedQuests);
    }

    public boolean isQuestPinned(@Nullable String questId) {
        return questId != null && hudPinnedQuests.contains(questId.trim());
    }

    public boolean pinQuest(@Nullable String questId) {
        if (questId == null) {
            return false;
        }
        String id = questId.trim();
        if (id.isEmpty() || hudPinnedQuests.contains(id) || hudPinnedQuests.size() >= MAX_PINNED_QUESTS) {
            return false;
        }
        hudPinnedQuests.add(id);
        return true;
    }

    /**
     * Pins a quest the game wants the player to follow, making room when the tracker is full: a pin that is not
     * showing goes first, else the last row.
     *
     * @param showing true for a pinned id the HUD is drawing now
     * @return the pin that was given up for it, or null when there was room, the quest was already pinned, or the id
     *     is blank
     */
    @Nullable
    public String pinQuestMakingRoom(@Nullable String questId, @Nonnull java.util.function.Predicate<String> showing) {
        if (questId == null) {
            return null;
        }
        String id = questId.trim();
        if (id.isEmpty() || hudPinnedQuests.contains(id)) {
            return null;
        }
        if (hudPinnedQuests.size() < MAX_PINNED_QUESTS) {
            hudPinnedQuests.add(id);
            return null;
        }
        int give = hudPinnedQuests.size() - 1;
        for (int i = 0; i < hudPinnedQuests.size(); i++) {
            if (!showing.test(hudPinnedQuests.get(i))) {
                give = i;
                break;
            }
        }
        return hudPinnedQuests.set(give, id);
    }

    /** How many auto pin marks are kept. Older ones are for quests long finished. */
    private static final int MAX_AUTO_PIN_MARKS = 64;

    public boolean wasQuestAutoPinned(@Nonnull String townAndQuestKey) {
        return hudAutoPinnedQuests.contains(townAndQuestKey);
    }

    /** @return false when it was already marked */
    public boolean markQuestAutoPinned(@Nonnull String townAndQuestKey) {
        if (townAndQuestKey.isBlank() || hudAutoPinnedQuests.contains(townAndQuestKey)) {
            return false;
        }
        hudAutoPinnedQuests.add(townAndQuestKey);
        while (hudAutoPinnedQuests.size() > MAX_AUTO_PIN_MARKS) {
            hudAutoPinnedQuests.removeFirst();
        }
        return true;
    }

    private void decodeAutoPinnedQuests(@Nullable String encoded) {
        hudAutoPinnedQuests.clear();
        if (encoded == null || encoded.isBlank()) {
            return;
        }
        for (String line : encoded.split("\n")) {
            if (!line.isBlank()) {
                markQuestAutoPinned(line.trim());
            }
        }
    }

    public boolean unpinQuest(@Nullable String questId) {
        return questId != null && hudPinnedQuests.remove(questId.trim());
    }

    public boolean retainPinnedQuests(@Nonnull Set<String> activeQuestIds) {
        return hudPinnedQuests.removeIf(id -> !activeQuestIds.contains(id));
    }

    public int activePinnedQuestCount(@Nonnull Set<String> activeQuestIds) {
        int count = 0;
        for (String id : hudPinnedQuests) {
            if (activeQuestIds.contains(id)) {
                count++;
            }
        }
        return count;
    }

    private void decodePinnedQuests(@Nullable String encoded) {
        hudPinnedQuests.clear();
        if (encoded == null || encoded.isBlank()) {
            return;
        }
        for (String line : encoded.split("\n")) {
            if (hudPinnedQuests.size() >= MAX_PINNED_QUESTS) {
                break;
            }
            pinQuest(line);
        }
    }

    @Nonnull
    private String encodePinnedQuests() {
        return String.join("\n", hudPinnedQuests);
    }

    private static boolean valueOr(@Nullable Boolean value, boolean fallback) {
        return value != null ? value : fallback;
    }

    @Nonnull
    private static String placement(@Nullable String value, @Nonnull String fallback) {
        if (value == null) {
            return fallback;
        }
        return switch (value.trim().toUpperCase()) {
            case "TOP_LEFT", "TOP_RIGHT", "BOTTOM_LEFT", "BOTTOM_RIGHT", "CUSTOM" -> value.trim().toUpperCase();
            default -> fallback;
        };
    }

    private static int offset(@Nullable Integer value, int fallback) {
        return value != null ? offset(value.intValue(), fallback) : fallback;
    }

    private static int offset(int value, int fallback) {
        if (value < 0) {
            return 0;
        }
        return Math.min(value, 4000);
    }

    private static int questYOffset(@Nullable Integer value, @Nonnull String placement) {
        int resolved = offset(value, 164);
        // Move the old preset default far enough below the full status panel.
        return (resolved == 130 || resolved == 144) && !"CUSTOM".equals(placement) ? 164 : resolved;
    }

    private static float clampOpacity(float value) {
        if (!Float.isFinite(value)) {
            return 0f;
        }
        return Math.max(0f, Math.min(1f, value));
    }

    private static int clampSpeechVolume(int value) {
        return Math.max(0, Math.min(100, value));
    }

    @Nonnull
    private static String trimOrEmpty(@Nullable String value) {
        return value != null ? value.trim() : "";
    }

    @Nullable
    private static String emptyOrNull(@Nonnull String value) {
        return value.isEmpty() ? null : value;
    }
}
