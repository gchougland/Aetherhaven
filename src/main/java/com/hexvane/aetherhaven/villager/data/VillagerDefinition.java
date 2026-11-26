package com.hexvane.aetherhaven.villager.data;

import com.google.gson.annotations.SerializedName;
import com.hexvane.aetherhaven.hud.AetherhavenCalendar;
import com.hexvane.aetherhaven.schedule.VillagerScheduleDefinition;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Gameplay metadata for an NPC role (dialogue keys, rep, inn pool, schedule location bindings). Loaded from
 * {@code Server/Aetherhaven/Villagers/}. {@link #getNpcRoleId()} matches Hytale {@code NPCComponent} role name.
 */
public final class VillagerDefinition {
    /** Optional integration override; omitted roles use the standard recruitment ladder. */
    private Integer minimumTownLevel;
    public int getMinimumTownLevel() { return minimumTownLevel == null ? 0 : Math.clamp(minimumTownLevel, 1, 6); }

    @SerializedName("npcRoleId")
    private String npcRoleId = "";

    @SerializedName("dialogueVillagerKind")
    private String dialogueVillagerKind = "";

    @SerializedName("residentTreeId")
    @Nullable
    private String residentTreeId;

    @SerializedName("visitorTreeId")
    @Nullable
    private String visitorTreeId;

    @SerializedName("scheduleRoleId")
    @Nullable
    private String scheduleRoleId;

    @SerializedName("workConstructionId")
    @Nullable
    private String workConstructionId;

    /** Optional explicit recruitment quest for villagers sharing another resident's workplace. */
    @SerializedName("moveInQuestId")
    private String moveInQuestId;

    @Nullable
    public String getMoveInQuestId() {
        return moveInQuestId == null || moveInQuestId.isBlank() ? null : moveInQuestId.trim();
    }

    @SerializedName("workEquipmentProfileId")
    @Nullable
    private String workEquipmentProfileId;

    @SerializedName("scheduleSharedLocations")
    @Nullable
    private Map<String, String> scheduleSharedLocations;

    @SerializedName("reputationMilestones")
    @Nullable
    private List<VillagerReputationMilestoneJson> reputationMilestones;

    @SerializedName("displayName")
    @Nullable
    private String displayName;

    /** File name under {@code Icons/ModelsGenerated/} (e.g. {@code Merchant.png}) or null to use fallback. */
    @SerializedName("portraitIcon")
    @Nullable
    private String portraitIcon;

    @SerializedName("uiSortOrder")
    @Nullable
    private Integer uiSortOrder;

    @SerializedName("innPoolEligible")
    @Nullable
    private Boolean innPoolEligible;

    @SerializedName("innPoolOrder")
    @Nullable
    private Integer innPoolOrder;

    /** Relative spawn chance in the daily inn visitor pool (default 1). */
    @SerializedName("innPoolWeight")
    @Nullable
    private Integer innPoolWeight;

    @SerializedName("visitorBindingKind")
    @Nullable
    private String visitorBindingKind;

    /** When non-empty, the town must satisfy these before this villager can appear in the inn pool. */
    @SerializedName("innPoolRequires")
    @Nullable
    private InnPoolRequires innPoolRequires;

    /** Prefab-local spawn cell at the inn; overrides visitor slot rotation when set (length 3). */
    @SerializedName("innPoolSpawnLocal")
    @Nullable
    private int[] innPoolSpawnLocal;

    @SerializedName("weeklySchedule")
    @Nullable
    private VillagerScheduleDefinition weeklySchedule;

    @SerializedName("dailyTalkBonus")
    @Nullable
    private Integer dailyTalkBonus;

    /** Item ids that grant maximum gift reputation for this role. */
    @SerializedName("giftLoves")
    @Nullable
    private List<String> giftLoves;

    @SerializedName("giftLikes")
    @Nullable
    private List<String> giftLikes;

    @SerializedName("giftDislikes")
    @Nullable
    private List<String> giftDislikes;

    /**
     * Items this villager gives the player during Wintertide. When present, this list wins over the built-in
     * kind tables so crossmod villagers can set their own presents.
     */
    @SerializedName("wintertideGifts")
    @Nullable
    private List<WintertideGiftJson> wintertideGifts;

    /** Translation keys for generic hub greetings (see {@code bodyMode} {@code villager_greeting}). */
    @SerializedName("dialogueGreetingLangKeys")
    @Nullable
    private List<String> dialogueGreetingLangKeys;

    /** Translation keys mixed into greetings as occasional gift hints. */
    @SerializedName("dialogueGiftHintLangKeys")
    @Nullable
    private List<String> dialogueGiftHintLangKeys;

    /** Optional calendar birthday (season name + day 1–28). Omitted means no birthday event. */
    @SerializedName("birthdaySeason")
    @Nullable
    private String birthdaySeason;

    @SerializedName("birthdayDay")
    @Nullable
    private Integer birthdayDay;

    /** Hub greetings used on the villager's birthday instead of {@link #dialogueGreetingLangKeys}. */
    @SerializedName("dialogueBirthdayGreetingLangKeys")
    @Nullable
    private List<String> dialogueBirthdayGreetingLangKeys;

    /**
     * When false, no reputation bar, gifts, or reputation gains. Omitted defaults to true for essential villagers.
     */
    @SerializedName("befriendable")
    @Nullable
    private Boolean befriendable;

    /** Optional dialogue speech voice profile id (see {@code Server/Aetherhaven/SpeechVoices/}). */
    @SerializedName("speechVoiceId")
    @Nullable
    private String speechVoiceId;

    @Nonnull
    public String getNpcRoleId() {
        return npcRoleId != null ? npcRoleId.trim() : "";
    }

    @Nonnull
    public String getDialogueVillagerKind() {
        return dialogueVillagerKind != null ? dialogueVillagerKind.trim() : "";
    }

    @Nullable
    public String getResidentTreeId() {
        return residentTreeId;
    }

    @Nullable
    public String getVisitorTreeId() {
        return visitorTreeId;
    }

    /**
     * When non-blank, schedule JSON path key; defaults to {@link #getNpcRoleId()}.
     */
    @Nonnull
    public String effectiveScheduleRoleId() {
        if (scheduleRoleId != null && !scheduleRoleId.isBlank()) {
            return scheduleRoleId.trim();
        }
        return getNpcRoleId();
    }

    @Nullable
    public String getWorkConstructionId() {
        return workConstructionId != null && !workConstructionId.isBlank() ? workConstructionId.trim() : null;
    }

    @Nullable
    public String getWorkEquipmentProfileId() {
        return workEquipmentProfileId != null && !workEquipmentProfileId.isBlank() ? workEquipmentProfileId.trim() : null;
    }

    @Nonnull
    public Map<String, String> getScheduleSharedLocations() {
        if (scheduleSharedLocations == null || scheduleSharedLocations.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new HashMap<>(scheduleSharedLocations));
    }

    @Nullable
    public String sharedConstructionIdForLocationSymbol(@Nonnull String locationSymbol) {
        String k = locationSymbol.trim().toLowerCase();
        if (k.isEmpty() || scheduleSharedLocations == null) {
            return null;
        }
        for (var e : scheduleSharedLocations.entrySet()) {
            if (e.getKey() != null && e.getKey().trim().equalsIgnoreCase(k)) {
                String v = e.getValue();
                return v != null && !v.isBlank() ? v.trim() : null;
            }
        }
        return null;
    }

    @Nonnull
    public List<VillagerReputationMilestoneJson> getReputationMilestones() {
        if (reputationMilestones == null) {
            return List.of();
        }
        return Collections.unmodifiableList(new ArrayList<>(reputationMilestones));
    }

    @Nullable
    public String getDisplayName() {
        return displayName;
    }

    @Nullable
    public String getPortraitIcon() {
        return portraitIcon;
    }

    public int getUiSortOrder() {
        return uiSortOrder != null ? uiSortOrder : 1000;
    }

    public boolean isInnPoolEligible() {
        return Boolean.TRUE.equals(innPoolEligible);
    }

    public int getInnPoolOrder() {
        return innPoolOrder != null ? innPoolOrder : 0;
    }

    public int getInnPoolWeight() {
        return innPoolWeight != null && innPoolWeight > 0 ? innPoolWeight : 1;
    }

    @Nullable
    public String getVisitorBindingKind() {
        if (visitorBindingKind == null || visitorBindingKind.isBlank()) {
            return null;
        }
        return visitorBindingKind.trim();
    }

    @Nonnull
    public InnPoolRequires getInnPoolRequires() {
        return innPoolRequires != null ? innPoolRequires : InnPoolRequires.EMPTY;
    }

    @Nullable
    public int[] getInnPoolSpawnLocal() {
        return innPoolSpawnLocal != null && innPoolSpawnLocal.length == 3 ? innPoolSpawnLocal : null;
    }

    @Nullable
    public VillagerScheduleDefinition getWeeklySchedule() {
        return weeklySchedule;
    }

    public int getDailyTalkBonusOrDefault(int defaultValue) {
        return dailyTalkBonus != null ? dailyTalkBonus : defaultValue;
    }

    @Nonnull
    public List<String> getGiftLoves() {
        return listOrEmpty(giftLoves);
    }

    @Nonnull
    public List<String> getGiftLikes() {
        return listOrEmpty(giftLikes);
    }

    @Nonnull
    public List<String> getGiftDislikes() {
        return listOrEmpty(giftDislikes);
    }

    @Nonnull
    public List<WintertideGiftJson> getWintertideGifts() {
        if (wintertideGifts == null || wintertideGifts.isEmpty()) {
            return List.of();
        }
        return Collections.unmodifiableList(new ArrayList<>(wintertideGifts));
    }

    /** Appends item ids for crossmod gift patches (dedupes, case-sensitive ids). */
    public void appendGiftLoves(@Nonnull List<String> ids) {
        giftLoves = appendUnique(giftLoves, ids);
    }

    public void appendGiftLikes(@Nonnull List<String> ids) {
        giftLikes = appendUnique(giftLikes, ids);
    }

    public void appendGiftDislikes(@Nonnull List<String> ids) {
        giftDislikes = appendUnique(giftDislikes, ids);
    }

    @Nonnull
    private static List<String> appendUnique(@Nullable List<String> existing, @Nonnull List<String> add) {
        ArrayList<String> out = existing != null ? new ArrayList<>(existing) : new ArrayList<>();
        for (String raw : add) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String id = raw.trim();
            if (!out.contains(id)) {
                out.add(id);
            }
        }
        return out;
    }

    @Nonnull
    public List<String> getDialogueGreetingLangKeys() {
        return listOrEmpty(dialogueGreetingLangKeys);
    }

    @Nonnull
    public List<String> getDialogueGiftHintLangKeys() {
        return listOrEmpty(dialogueGiftHintLangKeys);
    }

    @Nonnull
    public List<String> getDialogueBirthdayGreetingLangKeys() {
        return listOrEmpty(dialogueBirthdayGreetingLangKeys);
    }

    public boolean hasBirthday() {
        return resolveBirthdaySeason() != null && resolveBirthdayDay() != null;
    }

    @Nullable
    public AetherhavenCalendar.Season getBirthdaySeasonOrNull() {
        return resolveBirthdaySeason();
    }

    @Nullable
    public Integer getBirthdayDayOrNull() {
        return resolveBirthdayDay();
    }

    public boolean matchesBirthday(@Nonnull AetherhavenCalendar.CalendarDate date) {
        AetherhavenCalendar.Season season = resolveBirthdaySeason();
        Integer day = resolveBirthdayDay();
        return season != null && day != null && date.season() == season && date.dayOfSeason() == day;
    }

    @Nullable
    private AetherhavenCalendar.Season resolveBirthdaySeason() {
        return AetherhavenCalendar.parseSeason(birthdaySeason);
    }

    @Nullable
    private Integer resolveBirthdayDay() {
        if (birthdayDay == null || birthdayDay < 1 || birthdayDay > AetherhavenCalendar.DAYS_PER_SEASON) {
            return null;
        }
        return birthdayDay;
    }

    /** True when omitted (essential villagers stay befriendable by default). */
    public boolean isBefriendable() {
        return befriendable == null || befriendable;
    }

    @Nullable
    public String getSpeechVoiceId() {
        return speechVoiceId != null && !speechVoiceId.isBlank() ? speechVoiceId.trim() : null;
    }

    @Nonnull
    private static List<String> listOrEmpty(@Nullable List<String> in) {
        if (in == null || in.isEmpty()) {
            return List.of();
        }
        return Collections.unmodifiableList(new ArrayList<>(in));
    }
}
