package com.hexvane.aetherhaven.townsfolk.data;

import com.google.gson.annotations.SerializedName;
import com.hexvane.aetherhaven.construction.MaterialRequirement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

public final class TownsfolkCharacterDefinition {
    /** A settlement resident has the same character data as any pool resident, but is never a random arrival. */
    static TownsfolkCharacterDefinition settledResident(String id, String name, String model, String species) {
        var character = new TownsfolkCharacterDefinition();
        character.id = id;
        character.displayName = name;
        character.race = species;
        character.modelAssetId = model;
        if ("kweebec".equals(species)) {
            character.startingSkills = java.util.Map.of("farming", 2, "mining", 2);
        }
        character.personalityIds = List.of("kweebec".equals(species) ? "kweebec_forestfolk" : "feran_sunseeker");
        character.allowedAssignmentKinds = "kweebec".equals(species) ? List.of("idle", "tourist") : List.of("idle", "tourist", "guard");
        return character;
    }

    /** Authored per character. Omitted skills start at 1 and attributes at 5; skill 0 means incapable. */
    private java.util.Map<String, Integer> startingAttributes;
    private java.util.Map<String, Integer> startingSkills;

    public java.util.Map<String, Integer> getStartingAttributes() {
        return startingAttributes == null ? java.util.Map.of() : java.util.Collections.unmodifiableMap(startingAttributes);
    }

    public java.util.Map<String, Integer> getStartingSkills() {
        return startingSkills == null ? java.util.Map.of() : java.util.Collections.unmodifiableMap(startingSkills);
    }

    @SerializedName("id")
    private String id = "";

    @SerializedName("displayName")
    @Nullable
    private String displayName;

    @SerializedName("gender")
    @Nullable
    private String gender;

    @SerializedName("race")
    @Nullable
    private String race;

    @SerializedName("modelAssetId")
    private String modelAssetId = "";

    /** Optional portrait PNG under {@code Icons/ModelsGenerated/} (overrides {@link #modelAssetId}.png). */
    @SerializedName("portraitIcon")
    @Nullable
    private String portraitIcon;

    /** All personality traits for this character (fixed in data; not chosen at spawn). */
    @SerializedName("personalityIds")
    @Nullable
    private List<String> personalityIds;

    @SerializedName("allowedAssignmentKinds")
    @Nullable
    private List<String> allowedAssignmentKinds;

    @SerializedName("befriendable")
    @Nullable
    private Boolean befriendable;

    /** Equipment profile for guards or job visuals (see Server/Aetherhaven/Equipment/). */
    @SerializedName("equipmentProfileId")
    @Nullable
    private String equipmentProfileId;

    /** Optional model scale multiplier (1.0 = default). Applied when the character model is set on spawn. */
    @SerializedName("modelScale")
    @Nullable
    private Float modelScale;

    /** Optional dialogue speech voice profile id (see {@code Server/Aetherhaven/SpeechVoices/}). */
    @SerializedName("speechVoiceId")
    @Nullable
    private String speechVoiceId;

    /** Items a tourist asks for before accepting the house quest ({@code q_house_townsfolk}). */
    @SerializedName("moveInRequirements")
    @Nullable
    private List<MaterialRequirement> moveInRequirements;

    /** When set, hide from new pool draws unless this plugin is loaded (crossmod townsfolk). */
    @SerializedName("requiresOptionalPlugin")
    @Nullable
    private TownsfolkOptionalPluginRequirement requiresOptionalPlugin;

    @Nonnull
    public String getId() {
        return id != null ? id.trim() : "";
    }

    @Nullable
    public String getDisplayName() {
        return displayName != null && !displayName.isBlank() ? displayName.trim() : null;
    }

    @Nullable
    public String getGender() {
        return gender;
    }

    @Nullable
    public String getRace() {
        return race;
    }

    @Nonnull
    public String getModelAssetId() {
        return modelAssetId != null ? modelAssetId.trim() : "";
    }

    @Nullable
    public String getPortraitIcon() {
        return portraitIcon != null && !portraitIcon.isBlank() ? portraitIcon.trim() : null;
    }

    @Nonnull
    public List<String> getPersonalityIds() {
        return listOrEmpty(personalityIds);
    }

    @Nonnull
    public List<String> getAllowedAssignmentKinds() {
        return listOrEmpty(allowedAssignmentKinds);
    }

    public boolean isBefriendable() {
        return Boolean.TRUE.equals(befriendable);
    }

    @Nullable
    public String getEquipmentProfileId() {
        return equipmentProfileId != null && !equipmentProfileId.isBlank() ? equipmentProfileId.trim() : null;
    }

    /** @return custom model scale when {@code modelScale} is set and valid; otherwise {@code null} */
    @Nullable
    public Float getModelScale() {
        if (modelScale == null || modelScale <= 0f || Float.isNaN(modelScale) || Float.isInfinite(modelScale)) {
            return null;
        }
        return modelScale;
    }

    @Nullable
    public String getSpeechVoiceId() {
        return speechVoiceId != null && !speechVoiceId.isBlank() ? speechVoiceId.trim() : null;
    }

    @Nonnull
    public List<MaterialRequirement> getMoveInRequirements() {
        if (moveInRequirements == null || moveInRequirements.isEmpty()) {
            return List.of();
        }
        return Collections.unmodifiableList(new ArrayList<>(moveInRequirements));
    }

    @Nullable
    public TownsfolkOptionalPluginRequirement getRequiresOptionalPlugin() {
        return requiresOptionalPlugin;
    }

    public boolean supportsAssignment(@Nonnull String assignmentKind) {
        String want = assignmentKind.trim().toLowerCase();
        if ("kweebec".equalsIgnoreCase(getRace()) && ("guard".equals(want) || "guild_adventurer".equals(want))) {
            return false;
        }
        for (String k : getAllowedAssignmentKinds()) {
            if (k != null && k.trim().equalsIgnoreCase(want)) {
                return true;
            }
        }
        return false;
    }

    @Nonnull
    private static List<String> listOrEmpty(@Nullable List<String> in) {
        if (in == null || in.isEmpty()) {
            return List.of();
        }
        return Collections.unmodifiableList(new ArrayList<>(in));
    }
}
