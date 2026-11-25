package com.hexvane.aetherhaven.config;

import com.hexvane.aetherhaven.post.PostRules;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import javax.annotation.Nonnull;

/** Limits of player mail against spam (design B.4). JSON key: {@code PlayerMail}. The on/off switch is {@code PlayerMailEnabled}. */
public final class PlayerMailConfig {
    public static final BuilderCodec<PlayerMailConfig> CODEC =
        BuilderCodec.builder(PlayerMailConfig.class, PlayerMailConfig::new)
            .append(new KeyedCodec<>("MaxStacks", Codec.INTEGER), (o, v) -> o.maxStacks = v != null ? v : 4, o -> o.maxStacks)
            .documentation("Stacks one letter may carry (default 4, at most 4).")
            .add()
            .append(new KeyedCodec<>("SendsPerHour", Codec.INTEGER), (o, v) -> o.sendsPerHour = v != null ? v : 10, o -> o.sendsPerHour)
            .documentation("Letters one player may send in a real hour (default 10).")
            .add()
            .append(new KeyedCodec<>("SendsPerDay", Codec.INTEGER), (o, v) -> o.sendsPerDay = v != null ? v : 30, o -> o.sendsPerDay)
            .documentation("Letters one player may send in a real day (default 30).")
            .add()
            .append(new KeyedCodec<>("InboxCap", Codec.INTEGER), (o, v) -> o.inboxCap = v != null ? v : 40, o -> o.inboxCap)
            .documentation("Player letters that may wait for one recipient before more are refused (default 40).")
            .add()
            .build();

    private int maxStacks = 4;
    private int sendsPerHour = 10;
    private int sendsPerDay = 30;
    private int inboxCap = 40;

    @Nonnull
    public PostRules.Limits limits() {
        return new PostRules.Limits(maxStacks, sendsPerHour, sendsPerDay, inboxCap);
    }
}
