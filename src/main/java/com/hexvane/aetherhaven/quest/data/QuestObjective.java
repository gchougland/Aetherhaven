package com.hexvane.aetherhaven.quest.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

public final class QuestObjective {
    @SerializedName("id")
    @Nullable
    private String id;

    @SerializedName("kind")
    @Nullable
    private String kind;

    @SerializedName("text")
    @Nullable
    private String text;

    @SerializedName("textLangKey")
    @Nullable
    private String textLangKey;

    /** A shorter line for the HUD quest tracker. The journal keeps {@link #textLangKey}. */
    @SerializedName("hudTextLangKey")
    @Nullable
    private String hudTextLangKey;

    /**
     * For the {@code workplace_*} kinds: the one workplace type that counts, by its id (for example {@code smelting}).
     * Leave it out and any type counts.
     */
    @SerializedName("workType")
    @Nullable
    private String workType;

    @SerializedName("constructionId")
    @Nullable
    private String constructionId;

    /** For {@code kind: item_crafted}. */
    @SerializedName("itemId")
    @Nullable
    private String itemId;

    @SerializedName("npcRoleId")
    @Nullable
    private String npcRoleId;

    /** For {@code kind: entity_kills}. */
    @SerializedName("killCount")
    private int killCount;

    @SerializedName("entityTagsAny")
    @Nullable
    private List<String> entityTagsAny;

    @SerializedName("entityIdsAny")
    @Nullable
    private List<String> entityIdsAny;

    /**
     * For {@code entity_kills}: kills made before the quest starts count too, so a boss slain early need not be
     * fought again once its quest opens. Earlier kills are remembered for a quest the town has not finished.
     */
    @SerializedName("countEarlierKills")
    private boolean countEarlierKills;

    @SerializedName("entityTagsAll")
    @Nullable
    private List<String> entityTagsAll;

    @SerializedName("excludeEntityIds")
    @Nullable
    private List<String> excludeEntityIds;

    @SerializedName("excludeTagsAny")
    @Nullable
    private List<String> excludeTagsAny;

    /** For {@code kind: addon}: the objective type an addon registered ({@code api.AddonQuestObjectives}). */
    @SerializedName("type")
    @Nullable
    private JsonElement type;

    /**
     * For {@code kind: addon}: the count to reach. Left out, it is 1. Kept as written, like {@code type}: a pack
     * that already used either word for something else on another kind of objective must still load.
     */
    @SerializedName("required")
    @Nullable
    private JsonElement required;

    /**
     * For the landmark kinds (design 14.2): which landmark the step is about. Either a selector, resolved when the
     * quest is offered ({@code {"tag": "ruin", "state": ["WILD"], "near": "town", "maxDistance": 600, "bind": "fort"}}),
     * or only a binding name naming a landmark an earlier step chose ({@code {"bind": "fort"}}). Left out, the step
     * uses the binding {@code landmark}.
     */
    @SerializedName("landmark")
    @Nullable
    private JsonObject landmark;

    /** For {@code kind: outpost_stage}: the stage the outpost must have reached ({@code CAMP}, {@code HOLD} and so on). */
    @SerializedName("stage")
    @Nullable
    private String stage;

    /** The objective exactly as its file wrote it, kept so an addon's provider can read fields of its own. */
    @Nullable
    private transient JsonObject raw;

    /** The addon objective type, or null. */
    @Nullable
    public String addonType() {
        if (type == null || !type.isJsonPrimitive() || !type.getAsJsonPrimitive().isString()) {
            return null;
        }
        String value = type.getAsString().trim();
        return value.isEmpty() ? null : value;
    }

    /** The count an addon objective asks for, at least 1. Anything that is not a number reads as 1. */
    public int required() {
        if (required == null || !required.isJsonPrimitive() || !required.getAsJsonPrimitive().isNumber()) {
            return 1;
        }
        return Math.max(1, required.getAsInt());
    }

    /** Called by the quest loader with this objective's own JSON object. */
    public void attachRaw(@Nullable JsonObject json) {
        this.raw = json;
    }

    /**
     * This objective as JSON for an addon's provider: the file's own object when the quest loader kept it, otherwise
     * the fields the base knows (id, kind, type, required).
     */
    @Nonnull
    public JsonObject rawOrBuilt() {
        if (raw != null) {
            return raw;
        }
        JsonObject built = new JsonObject();
        if (id != null) {
            built.addProperty("id", id);
        }
        if (kind != null) {
            built.addProperty("kind", kind);
        }
        if (addonType() != null) {
            built.addProperty("type", addonType());
        }
        built.addProperty("required", required());
        return built;
    }

    /** The landmark selector or binding reference, as written; null when the file gave none. */
    @Nullable
    public JsonObject landmark() {
        return landmark;
    }

    @Nullable
    public String stage() {
        return stage != null && !stage.isBlank() ? stage.trim() : null;
    }

    @Nullable
    public String id() {
        return id;
    }

    @Nullable
    public String kind() {
        return kind;
    }

    @Nullable
    public String text() {
        return text;
    }

    @Nullable
    public String textLangKey() {
        return textLangKey;
    }

    @Nullable
    public String hudTextLangKey() {
        return hudTextLangKey;
    }

    @Nullable
    public String workType() {
        return workType != null && !workType.isBlank() ? workType.trim() : null;
    }

    @Nullable
    public String constructionId() {
        return constructionId;
    }

    @Nullable
    public String itemId() {
        return itemId;
    }

    @Nullable
    public String npcRoleId() {
        return npcRoleId;
    }

    public int killCount() {
        return killCount;
    }

    public boolean countEarlierKills() {
        return countEarlierKills;
    }

    @Nonnull
    public List<String> entityTagsAnyOrEmpty() {
        return entityTagsAny != null ? entityTagsAny : List.of();
    }

    @Nonnull
    public List<String> entityIdsAnyOrEmpty() {
        return entityIdsAny != null ? entityIdsAny : List.of();
    }

    @Nonnull
    public List<String> entityTagsAllOrEmpty() {
        return entityTagsAll != null ? entityTagsAll : List.of();
    }

    @Nonnull
    public List<String> excludeEntityIdsOrEmpty() {
        return excludeEntityIds != null ? excludeEntityIds : List.of();
    }

    @Nonnull
    public List<String> excludeTagsAnyOrEmpty() {
        return excludeTagsAny != null ? excludeTagsAny : List.of();
    }

    public boolean hasEntityKillFilters() {
        return !entityTagsAnyOrEmpty().isEmpty()
            || !entityIdsAnyOrEmpty().isEmpty()
            || !entityTagsAllOrEmpty().isEmpty();
    }
}
