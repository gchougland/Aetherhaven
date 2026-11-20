package com.hexvane.aetherhaven.noticeboard;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What a town remembers about its Notice Board: today's daily requests and who answered them. Saved inside the town
 * record by Gson: plain fields, a no-argument constructor, and getters that tolerate fields missing from older saves.
 */
public final class TownNoticeBoard {
    /** The dawn-aligned game day the requests were posted for. Null until the first posting (game days are negative). */
    @Nullable
    private Long day;
    @Nullable
    private List<Request> requests;
    private boolean bonusPaid;

    public TownNoticeBoard() {}

    @Nullable
    public Long getDay() {
        return day;
    }

    @Nonnull
    public List<Request> getRequests() {
        if (requests == null) {
            requests = new ArrayList<>();
        }
        return requests;
    }

    public boolean isBonusPaid() {
        return bonusPaid;
    }

    public void setBonusPaid(boolean bonusPaid) {
        this.bonusPaid = bonusPaid;
    }

    /** Replaces yesterday's requests with a fresh posting for {@code newDay}. */
    public void post(long newDay, @Nonnull List<Request> fresh) {
        day = newDay;
        requests = new ArrayList<>(fresh);
        bonusPaid = false;
    }

    /** One villager asking for a few common items. */
    public static final class Request {
        private String villagerRoleId;
        private String kind;
        private String itemId;
        private int count;
        private int gold;
        /** The player who handed the items over, as a UUID string; null while the request is open. */
        @Nullable
        private String fulfilledBy;

        public Request() {}

        public Request(@Nonnull String villagerRoleId, @Nonnull String kind, @Nonnull String itemId, int count, int gold) {
            this.villagerRoleId = villagerRoleId;
            this.kind = kind;
            this.itemId = itemId;
            this.count = count;
            this.gold = gold;
        }

        @Nonnull
        public String getVillagerRoleId() {
            return villagerRoleId == null ? "" : villagerRoleId;
        }

        @Nonnull
        public String getKind() {
            return kind == null ? "" : kind;
        }

        @Nonnull
        public String getItemId() {
            return itemId == null ? "" : itemId;
        }

        public int getCount() {
            return count;
        }

        public int getGold() {
            return gold;
        }

        @Nullable
        public String getFulfilledBy() {
            return fulfilledBy;
        }

        public boolean isDone() {
            return fulfilledBy != null && !fulfilledBy.isBlank();
        }

        public void setFulfilledBy(@Nullable String playerUuid) {
            fulfilledBy = playerUuid;
        }
    }
}
