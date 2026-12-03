package com.hexvane.aetherhaven.projects;

import java.util.LinkedHashMap;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What a town remembers about Town Projects. Saved inside the town record by Gson: plain fields, a no-argument
 * constructor, string keys in maps, and getters that tolerate fields missing from older saves.
 */
public final class TownProjects {
    /** One project's progress in this town. */
    public static final class Progress {
        /** Delivered so far, by requirement key ({@code item:Id}, {@code type:Id} or {@code gold}). */
        private Map<String, Integer> delivered;
        /** Units each player gave, by player UUID string. */
        private Map<String, Integer> contributors;
        /** Last known display name of each contributor, by player UUID string, for the page. */
        private Map<String, String> names;
        private boolean completed;
        /** The perk as it was when the project was finished, so a later data change never takes it away. */
        private String perkType;
        private int perkAmount;

        public Progress() {}

        @Nonnull
        public Map<String, Integer> delivered() {
            if (delivered == null) delivered = new LinkedHashMap<>();
            return delivered;
        }

        @Nonnull
        public Map<String, Integer> contributors() {
            if (contributors == null) contributors = new LinkedHashMap<>();
            return contributors;
        }

        @Nonnull
        public Map<String, String> names() {
            if (names == null) names = new LinkedHashMap<>();
            return names;
        }

        public boolean isCompleted() {
            return completed;
        }

        /** Marks this entry done with the perk it gives (or none). Used by the Community Center's rooms. */
        public void completeWith(@Nullable String perkType, int perkAmount) {
            complete(perkType, perkAmount);
        }

        void complete(@Nullable String perkType, int perkAmount) {
            this.completed = true;
            this.perkType = perkType;
            this.perkAmount = perkAmount;
        }

        @Nullable
        public String getPerkType() {
            return perkType;
        }

        public int getPerkAmount() {
            return perkAmount;
        }
    }

    private Map<String, Progress> byProject;
    /** Thank-you gold waiting for contributors who were away, by player UUID string. */
    private Map<String, Integer> unclaimedGifts;
    /**
     * Community Center rooms whose repaired interior the world holds. A room is decided repaired by its progress entry;
     * this records that the swap really happened, so an interrupted swap is redone.
     */
    private java.util.List<String> appliedRooms;
    /** True once the old Town Projects contributions were handed back after the board was retired. */
    private boolean legacyRefunded;

    public TownProjects() {}

    @Nonnull
    public java.util.List<String> appliedRooms() {
        if (appliedRooms == null) appliedRooms = new java.util.ArrayList<>();
        return appliedRooms;
    }

    public boolean isLegacyRefunded() {
        return legacyRefunded;
    }

    public void setLegacyRefunded(boolean value) {
        legacyRefunded = value;
    }

    @Nonnull
    public Map<String, Progress> byProject() {
        if (byProject == null) byProject = new LinkedHashMap<>();
        return byProject;
    }

    @Nullable
    public Progress peek(@Nonnull String projectId) {
        return byProject == null ? null : byProject.get(projectId);
    }

    @Nonnull
    public Progress progress(@Nonnull String projectId) {
        return byProject().computeIfAbsent(projectId, k -> new Progress());
    }

    public boolean isCompleted(@Nonnull String projectId) {
        Progress p = peek(projectId);
        return p != null && p.isCompleted();
    }

    @Nonnull
    public Map<String, Integer> unclaimedGifts() {
        if (unclaimedGifts == null) unclaimedGifts = new LinkedHashMap<>();
        return unclaimedGifts;
    }
}
