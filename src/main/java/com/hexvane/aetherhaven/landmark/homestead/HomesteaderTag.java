package com.hexvane.aetherhaven.landmark.homestead;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Saved on a homesteader's entity: the found house they live at. It belongs to no town, so no town system knows
 * this entity; the tag is how the homestead finds its own resident (and any stray copy of them) after a restart.
 */
public final class HomesteaderTag implements Component<EntityStore> {
    public static final String COMPONENT_ID = "AetherhavenHomesteader";

    @Nonnull
    public static final BuilderCodec<HomesteaderTag> CODEC = BuilderCodec.builder(HomesteaderTag.class, HomesteaderTag::new)
        .append(new KeyedCodec<>("Landmark", Codec.STRING), (c, v) -> c.landmark = v == null ? "" : v, c -> c.landmark).add()
        .append(new KeyedCodec<>("Character", Codec.STRING), (c, v) -> c.character = v == null ? "" : v, c -> c.character).add()
        .build();

    @Nullable
    private static volatile ComponentType<EntityStore, HomesteaderTag> componentType;

    private String landmark = "";
    private String character = "";

    public HomesteaderTag() {}

    HomesteaderTag(@Nonnull String landmark, @Nonnull String character) {
        this.landmark = landmark;
        this.character = character;
    }

    static void register(@Nonnull ComponentRegistryProxy<EntityStore> registry) {
        componentType = registry.registerComponent(HomesteaderTag.class, COMPONENT_ID, CODEC);
    }

    @Nonnull
    static ComponentType<EntityStore, HomesteaderTag> getComponentType() {
        ComponentType<EntityStore, HomesteaderTag> t = componentType;
        if (t == null) {
            throw new IllegalStateException("HomesteaderTag is not registered");
        }
        return t;
    }

    @Nullable
    static ComponentType<EntityStore, HomesteaderTag> typeOrNull() {
        return componentType;
    }

    @Nonnull
    String landmark() {
        return landmark;
    }

    @Nonnull
    String character() {
        return character;
    }

    @Nonnull
    @Override
    public Component<EntityStore> clone() {
        return new HomesteaderTag(landmark, character);
    }
}
