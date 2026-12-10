package com.hexvane.aetherhaven.floatinggift;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.OrderPriority;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.entity.entities.ProjectileComponent;
import com.hypixel.hytale.server.core.modules.collision.CollisionModule;
import com.hypixel.hytale.server.core.modules.collision.TangiableEntitySpatialSystem;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.projectile.component.Projectile;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/**
 * Pops a floating gift when any projectile flies into it, checked from the projectile's side.
 * <p>
 * Thrown items (rubble, arrows and knives thrown by hand, spears) use {@code LaunchProjectileInteraction}, which spawns a
 * legacy {@link ProjectileComponent} entity marked {@link com.hypixel.hytale.server.core.modules.entity.component.Intangible}.
 * Its own hit code damages only living entities, and no spatial structure in 0.8 holds intangible entities, so the
 * gift's own scan in {@link FloatingGiftSystem} can never find one. The gifts themselves are tangible, so each
 * projectile looks them up instead. Bow and crossbow shots ({@link Projectile}) are checked here too; a pop is applied
 * once whichever path sees the hit first.
 */
public final class FloatingGiftProjectileHitSystem extends EntityTickingSystem<EntityStore> {
    /** Extra search distance past the swept segment, larger than any gift box. */
    private static final double SEARCH_MARGIN_BLOCKS = 4.0;

    private static final Query<EntityStore> QUERY = Query.and(
        TransformComponent.getComponentType(),
        BoundingBox.getComponentType(),
        Query.or(Projectile.getComponentType(), ProjectileComponent.getComponentType())
    );

    private static final Set<Dependency<EntityStore>> DEPENDENCIES = Set.of(
        new SystemDependency<>(Order.AFTER, TangiableEntitySpatialSystem.class, OrderPriority.CLOSEST)
    );

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return QUERY;
    }

    @Nonnull
    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return DEPENDENCIES;
    }

    @Override
    public void tick(
        float dt,
        int index,
        @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
        @Nonnull Store<EntityStore> store,
        @Nonnull CommandBuffer<EntityStore> commandBuffer
    ) {
        TransformComponent transform = archetypeChunk.getComponent(index, TransformComponent.getComponentType());
        BoundingBox boundingBox = archetypeChunk.getComponent(index, BoundingBox.getComponentType());
        if (transform == null || boundingBox == null) {
            return;
        }
        Vector3d to = new Vector3d(transform.getPosition());
        Vector3d from = new Vector3d(to);
        Velocity velocity = archetypeChunk.getComponent(index, Velocity.getComponentType());
        if (velocity != null) {
            Vector3d v = velocity.getVelocity();
            from.sub(v.x * dt, v.y * dt, v.z * dt);
        }
        Box projectileBox = boundingBox.getBoundingBox();
        Vector3d middle = new Vector3d(from).add(to).mul(0.5);
        double radius = from.distance(to) * 0.5 + SEARCH_MARGIN_BLOCKS;

        SpatialResource<Ref<EntityStore>, EntityStore> tangible =
            store.getResource(CollisionModule.get().getTangibleEntitySpatialResourceType());
        List<Ref<EntityStore>> nearby = SpatialResource.getThreadLocalReferenceList();
        nearby.clear();
        tangible.getSpatialStructure().collect(middle, radius, nearby);
        // Copy out: beginPop may reuse the thread-local list through other spatial lookups.
        List<Ref<EntityStore>> candidates = new ArrayList<>(nearby);
        for (Ref<EntityStore> giftRef : candidates) {
            if (giftRef == null || !giftRef.isValid()) {
                continue;
            }
            FloatingGiftComponent gift = commandBuffer.getComponent(giftRef, FloatingGiftComponent.getComponentType());
            if (gift == null || gift.getState() != FloatingGiftState.FLOATING) {
                continue;
            }
            TransformComponent giftTransform = commandBuffer.getComponent(giftRef, TransformComponent.getComponentType());
            BoundingBox giftBb = commandBuffer.getComponent(giftRef, BoundingBox.getComponentType());
            Velocity giftVelocity = commandBuffer.getComponent(giftRef, Velocity.getComponentType());
            if (giftTransform == null || giftBb == null || giftVelocity == null) {
                continue;
            }
            Box giftBox = FloatingGiftProjectileHits.worldBox(
                giftTransform.getPosition(), giftBb.getBoundingBox(), gift.getProjectileHitRadius()
            );
            if (FloatingGiftProjectileHits.sweptBoxHits(from, to, projectileBox, giftBox)) {
                FloatingGiftTriggers.beginPop(commandBuffer, giftRef, gift, giftTransform, giftVelocity, "projectile hit");
            }
        }
    }
}
