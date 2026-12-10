package com.hexvane.aetherhaven.bridge;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** One look of bridge, read from {@code Server/Aetherhaven/Bridges/<id>.json}. The bridge costs any wood or any stone, see {@link #resourceTypeId()}. */
public final class BridgeStyle {
    @Nullable
    private String id;
    private int order;
    @Nullable
    private String nameLangKey;
    @Nullable
    private String deckBlockId;
    @Nullable
    private String railBlockId;
    @Nullable
    private String postBlockId;
    /** What the bridge's sign asks for: {@code Wood_All} (any wood) or {@code Rock} (any stone). */
    @Nullable
    private String resourceTypeId;

    public BridgeStyle() {}

    public BridgeStyle(
        @Nonnull String id,
        int order,
        @Nonnull String nameLangKey,
        @Nonnull String deckBlockId,
        @Nonnull String railBlockId,
        @Nonnull String postBlockId
    ) {
        this.id = id;
        this.order = order;
        this.nameLangKey = nameLangKey;
        this.deckBlockId = deckBlockId;
        this.railBlockId = railBlockId;
        this.postBlockId = postBlockId;
    }

    public boolean valid() {
        return filled(id) && filled(nameLangKey) && filled(deckBlockId) && filled(railBlockId) && filled(postBlockId);
    }

    private static boolean filled(@Nullable String text) {
        return text != null && !text.isBlank();
    }

    @Nonnull
    public String id() {
        return id == null ? "" : id;
    }

    public int order() {
        return order;
    }

    @Nonnull
    public String nameLangKey() {
        return nameLangKey == null ? "" : nameLangKey;
    }

    @Nonnull
    public String deckBlockId() {
        return deckBlockId == null ? "" : deckBlockId;
    }

    @Nonnull
    public String railBlockId() {
        return railBlockId == null ? "" : railBlockId;
    }

    @Nonnull
    public String postBlockId() {
        return postBlockId == null ? "" : postBlockId;
    }

    /** Any wood or any stone, as base buildings ask; read from the deck block when the style does not say. */
    @Nonnull
    public String resourceTypeId() {
        if (resourceTypeId != null && !resourceTypeId.isBlank()) {
            return resourceTypeId;
        }
        return deckBlockId().startsWith("Rock_") ? BridgeCost.ANY_STONE : BridgeCost.ANY_WOOD;
    }

    @Nonnull
    public String blockId(@Nonnull BridgePlan.Part part) {
        return switch (part) {
            case DECK -> deckBlockId();
            case RAIL -> railBlockId();
            case POST -> postBlockId();
        };
    }
}
