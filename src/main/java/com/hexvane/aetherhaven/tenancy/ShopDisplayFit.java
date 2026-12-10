package com.hexvane.aetherhaven.tenancy;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.server.core.asset.common.CommonAsset;
import com.hypixel.hytale.server.core.asset.common.CommonAssetRegistry;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** Fits the visible item mesh into the area reserved for one copy on a fixture. */
public final class ShopDisplayFit {
    public record Placement(double[] offset, double[] rotation, float entityScale) {}
    record Bounds(Vector3d min, Vector3d max) {
        Bounds() {
            this(new Vector3d(Double.POSITIVE_INFINITY), new Vector3d(Double.NEGATIVE_INFINITY));
        }

        void include(Vector3d point) {
            min.min(point);
            max.max(point);
        }

        Bounds rotated(Quaterniond rotation) {
            Bounds result = new Bounds();
            for (int i = 0; i < 8; i++) {
                result.include(rotation.transform(new Vector3d((i & 1) == 0 ? min.x : max.x,
                    (i & 2) == 0 ? min.y : max.y, (i & 4) == 0 ? min.z : max.z)));
            }
            return result;
        }

        Vector3d size() {
            return max.sub(min, new Vector3d());
        }
    }

    private static final Bounds CUBE = new Bounds(new Vector3d(-16, 0, -16), new Vector3d(16, 32, 16));
    private record AngledModel(CommonAsset asset, double pitch, double yaw, double roll) {}
    private static final Map<AngledModel, Bounds> ANGLED_MODELS = new ConcurrentHashMap<>();
    private static final Map<CommonAsset, Bounds> MODELS = new ConcurrentHashMap<>();
    private record Key(ShopFixtureCatalog.Fixture fixture, int index, Item item) {}
    private static final Map<Key, Placement> PLACEMENTS = new ConcurrentHashMap<>();

    private ShopDisplayFit() {}

    static void clear() {
        PLACEMENTS.clear();
        MODELS.clear();
        ANGLED_MODELS.clear();
    }

    public static Placement fit(ShopFixtureCatalog.Fixture fixture, int index, String itemId) {
        Item item = Item.getAssetMap().getAsset(itemId);
        if (item == null || fixture.copySpace == null) {
            return new Placement(fixture.copies().get(index), TenancyDisplays.rotationFor(fixture, index, itemId), 0.85f * fixture.scale());
        }
        return PLACEMENTS.computeIfAbsent(new Key(fixture, index, item), ShopDisplayFit::resolve);
    }

    private static Placement resolve(Key key) {
        var fixture = key.fixture;
        var item = key.item;
        String path = item.getModel();
        double itemScale = item.getScale();
        BlockType block = null;
        if (path == null && item.hasBlockType()) {
            block = BlockType.getAssetMap().getAsset(item.getBlockId());
            if (block != null) {
                path = block.getCustomModel();
                itemScale *= block.getCustomModelScale();
            }
        }
        CommonAsset asset = path == null ? null : CommonAssetRegistry.getByName(path);
        Bounds model = asset == null ? CUBE : MODELS.computeIfAbsent(asset, ShopDisplayFit::read);
        if (asset != null && block != null && block.isCubeDrawType()) {
            model = new Bounds(new Vector3d(model.min).min(CUBE.min), new Vector3d(model.max).max(CUBE.max));
        }
        double[] turn = TenancyDisplays.rotationFor(fixture, key.index, item.getId());
        // A placeable block and an already-flat item have their own resting base.
        if (turn != null && turn[0] == -90 && (block != null || model.size().y <= model.size().z)) turn = null;
        double[] anchor = fixture.copies().get(key.index);
        if (fixture.hookHeight > 0) {
            return mount(model, itemScale, anchor, fixture.copySpace, fixture.hookHeight, turn);
        }
        // Vanilla pelts are single sheets tilted back at the wrist, edge-on to a shopper.
        if ("Resources/Materials/Hide.blockymodel".equals(path)) turn = new double[] {-22.5, 0, 0};
        // Show the long side of the cast bar from the customer side of the fixture.
        if ("Resources/Materials/Ingot.blockymodel".equals(path)) turn = new double[] {0, 90, 0};
        if (asset != null && turn != null && (turn[0] % 90 != 0 || turn[1] % 90 != 0 || turn[2] % 90 != 0)) {
            var keyAngle = new AngledModel(asset, turn[0], turn[1], turn[2]);
            Bounds actual = ANGLED_MODELS.computeIfAbsent(keyAngle, k -> read(k.asset(),
                rotation(k.pitch(), k.yaw(), k.roll())));
            if (block != null && block.isCubeDrawType()) {
                Bounds cube = posed(CUBE, turn);
                actual = new Bounds(new Vector3d(actual.min).min(cube.min), new Vector3d(actual.max).max(cube.max));
            }
            return placePosed(actual, itemScale, anchor, fixture.copySpace, turn);
        }
        return place(model, itemScale, anchor, fixture.copySpace, turn);
    }

    static Placement place(Bounds model, double itemScale, double[] anchor, double[] space, double[] turn) {
        return placePosed(posed(model, turn), itemScale, anchor, space, turn);
    }

    private static Placement placePosed(Bounds posed, double itemScale, double[] anchor, double[] space, double[] turn) {
        Vector3d size = posed.size();
        double unit = fitUnit(size, space);
        // ItemUpdate renders one model unit at item.Scale * block.ModelScale * EntityScale / 64 blocks.
        float scale = (float) (64 * unit / (itemScale > 0 ? itemScale : 1));
        // A single horizontal quad needs separation from the supporting board for the depth buffer.
        double surface = anchor[1] + (size.y * unit < .001 ? .002 : 0);
        return new Placement(new double[] {anchor[0] - (posed.min.x + posed.max.x) * unit / 2,
            surface - posed.min.y * unit, anchor[2] - (posed.min.z + posed.max.z) * unit / 2}, turn, scale);
    }

    /** Keep the long axis vertical and the widest face visible between adjacent hooks. */
    static Placement mount(Bounds model, double itemScale, double[] anchor, double[] space, double hook,
                           double[] preferred) {
        Vector3d size = model.size();
        double[] turn = preferred;
        // Bows, crossbows and held tools may be authored barrel-forward rather than blade-up.
        if (size.y * 1.25 < Math.max(size.x, size.z)) {
            turn = size.z >= size.x ? new double[] {-90, 0, 0} : new double[] {0, 0, 90};
        }
        Bounds faced = posed(model, turn);
        if (faced.size().z > faced.size().x * 1.15) {
            double[] side = turn == null ? new double[3] : turn.clone();
            side[1] += 90;
            turn = side;
            faced = posed(model, turn);
        }
        double height = faced.size().y * fitUnit(faced.size(), space);
        double[] support = anchor.clone();
        support[1] = Math.max(support[1], hook - height * 0.8);
        return place(model, itemScale, support, space, turn);
    }

    private static Bounds posed(Bounds model, double[] turn) {
        return model.rotated(turn == null ? rotation(0,0,0) : rotation(turn[0], turn[1], turn[2]));
    }

    private static Quaterniond rotation(double pitch, double yaw, double roll) {
        return new Quaterniond().rotationYXZ(Math.PI + Math.toRadians(yaw), Math.toRadians(pitch), Math.toRadians(roll));
    }

    private static double fitUnit(Vector3d size, double[] space) {
        return Math.min(space[0] / Math.max(size.x, 0.001),
            Math.min(space[1] / Math.max(size.y, 0.001), space[2] / Math.max(size.z, 0.001)));
    }

    private static Bounds read(CommonAsset asset) {
        return read(asset, new Quaterniond());
    }

    private static Bounds read(CommonAsset asset, Quaterniond rotation) {
        byte[] bytes = asset.getBlob().join();
        return bytes == null ? CUBE.rotated(rotation)
            : measure(JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject(), rotation);
    }

    static Bounds measure(JsonObject model) {
        return measure(model, new Quaterniond());
    }

    static Bounds measure(JsonObject model, Quaterniond rotation) {
        Bounds bounds = new Bounds();
        visit(model.getAsJsonArray("nodes"), new Vector3d(), rotation, bounds);
        return bounds.min.isFinite() && bounds.size().lengthSquared() > 0 ? bounds : CUBE.rotated(rotation);
    }

    private static void visit(JsonArray nodes, Vector3d parent, Quaterniond parentRotation, Bounds bounds) {
        if (nodes == null) return;
        for (JsonElement element : nodes) {
            JsonObject node = element.getAsJsonObject();
            JsonObject q = node.getAsJsonObject("orientation");
            Quaterniond rotation = new Quaterniond(parentRotation);
            if (q != null) rotation.mul(new Quaterniond(number(q,"x",0), number(q,"y",0), number(q,"z",0), number(q,"w",1))).normalize();
            Vector3d center = parentRotation.transform(vector(node.getAsJsonObject("position"), 0)).add(parent);
            JsonObject shape = node.getAsJsonObject("shape");
            if (shape != null) {
                center.add(rotation.transform(vector(shape.getAsJsonObject("offset"), 0)));
                JsonObject settings = shape.getAsJsonObject("settings");
                if (settings != null && (!shape.has("visible") || shape.get("visible").getAsBoolean())) {
                    includeShape(shape, settings, center, rotation, bounds);
                }
            }
            visit(node.getAsJsonArray("children"), center, rotation, bounds);
        }
    }

    private static void includeShape(JsonObject shape, JsonObject settings, Vector3d center, Quaterniond rotation, Bounds bounds) {
        String type = shape.has("type") ? shape.get("type").getAsString() : "";
        JsonObject layout = shape.getAsJsonObject("textureLayout");
        if (layout == null || layout.size() == 0 || !("box".equals(type) || "quad".equals(type))) return;
        Vector3d half = vector(settings.getAsJsonObject("size"), 0);
        if ("quad".equals(type)) {
            String normal = settings.has("normal") ? settings.get("normal").getAsString() : "+Z";
            if (normal.endsWith("X")) half.set(0, half.y, half.x);
            else if (normal.endsWith("Y")) half.set(half.x, 0, half.y);
            else half.z = 0;
        }
        half.mul(vector(shape.getAsJsonObject("stretch"), 1)).mul(0.5);
        for (int i = 0; i < 8; i++) {
            boolean plusX = (i & 1) != 0, plusY = (i & 2) != 0, plusZ = (i & 4) != 0;
            if ("box".equals(type) && !layout.has(plusX ? "right" : "left")
                && !layout.has(plusY ? "top" : "bottom") && !layout.has(plusZ ? "front" : "back")) continue;
            bounds.include(rotation.transform(new Vector3d(plusX ? half.x : -half.x, plusY ? half.y : -half.y,
                plusZ ? half.z : -half.z)).add(center));
        }
    }

    private static Vector3d vector(JsonObject object, double fallback) {
        return new Vector3d(number(object, "x", fallback), number(object, "y", fallback), number(object, "z", fallback));
    }

    private static double number(JsonObject object, String key, double fallback) {
        return object == null || !object.has(key) ? fallback : object.get(key).getAsDouble();
    }
}
