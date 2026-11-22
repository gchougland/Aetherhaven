package com.hexvane.aetherhaven.museum.show;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.common.CommonAsset;
import com.hypixel.hytale.server.core.asset.common.CommonAssetRegistry;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * p3-rotate. A specimen is sent as the static model (m2-play-code: no animation sets, so it does not move), which the
 * client shows in its authored bind pose. Gibson posed every specimen in the exhibit editor, which draws the model in
 * frame 0 of its Idle clip. The fish models share Bluegill's Idle, whose frame 0 turns the whole body (the root chain
 * {@code Origin -> Pelvis}) about 91 degrees onto its side; his poses (roll -90 on the whale, the hammerhead and the
 * Snapjaw) undo that turn. Sent as a bind pose with the same angles, the body lay on its side in game.
 *
 * <p>The fold: the rigid turn and shift that frame 0 of the Idle clip gives the root chain's last node (everything
 * the model draws hangs under it) is folded into the entity's own rotation and position, so the static model stands
 * exactly as the editor draws the root of the clip. The stored pose numbers, the seat lines and the editor's gizmo are
 * unchanged; only what is sent differs. Limbs below the root keep their bind pose (in the editor too).
 *
 * <p>Entity drawing convention (editor DESIGN 4.2, pinned): {@code T(pos) * Ry(yaw) * Rx(pitch) * Rz(roll) * Ry(180) *
 * S(scale / 64)}, right-handed, model units at 64 a block.
 */
public final class SpecimenRest {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    /**
     * Frame 0 of the clip against the bind pose for the root chain's last node: {@code d} is its turn
     * (frame-0 rotation times the inverse of the bind rotation, quaternion x, y, z, w), {@code a} and {@code b} are
     * its pivot at frame 0 and in the bind pose, in model units.
     */
    public record Fold(@Nonnull String node, @Nonnull double[] d, @Nonnull double[] a, @Nonnull double[] b) {
        public static final Fold NONE = new Fold("", new double[] {0, 0, 0, 1}, new double[3], new double[3]);

        public boolean none() {
            return this == NONE || (Math.abs(d[0]) < 1e-9 && Math.abs(d[1]) < 1e-9 && Math.abs(d[2]) < 1e-9
                && Math.abs(a[0] - b[0]) < 1e-9 && Math.abs(a[1] - b[1]) < 1e-9 && Math.abs(a[2] - b[2]) < 1e-9);
        }
    }

    /** What is sent: degrees and blocks. */
    public record Sent(float pitch, float yaw, float roll, double x, double y, double z) {}

    private static final Map<String, Fold> CACHE = new ConcurrentHashMap<>();

    private SpecimenRest() {}

    /** The fold of a model asset's Idle frame 0, read once from the model and clip files; {@link Fold#NONE} when it has none. */
    @Nonnull
    public static Fold of(@Nonnull String modelId) {
        Fold known = CACHE.get(modelId);
        if (known != null) {
            return known;
        }
        Fold read = read(modelId);
        if (read != null) {
            CACHE.put(modelId, read);
            return read;
        }
        // a file not found or not readable now is not remembered: the next reconcile tries again
        return Fold.NONE;
    }

    /** Forgets the folds (an asset reload). */
    public static void clear() {
        CACHE.clear();
    }

    /** The fold read from the files; {@link Fold#NONE} when the model has no Idle (final); null when a file could not be read now. */
    @Nullable
    private static Fold read(@Nonnull String modelId) {
        try {
            ModelAsset asset = ModelAsset.getAssetMap().getAsset(modelId);
            if (asset == null || asset.getModel() == null) {
                return null;
            }
            ModelAsset.AnimationSet idle = asset.getAnimationSetMap() == null ? null : asset.getAnimationSetMap().get("Idle");
            if (idle == null || idle.getAnimations() == null || idle.getAnimations().length == 0 || idle.getAnimations()[0] == null) {
                return Fold.NONE;
            }
            JsonObject model = json(asset.getModel());
            JsonObject clip = json(idle.getAnimations()[0].getAnimation());
            if (model == null || clip == null) {
                LOG.atWarning().log("Museum specimen %s: its model or Idle file is not readable now; sent in its bind pose until it is", modelId);
                return null;
            }
            Fold fold = compute(model, clip);
            LOG.atInfo().log("Museum specimen %s: Idle frame 0 turns %s by %.1f degrees (folded into the sent pose)", modelId, fold.node(),
                Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(fold.d()[3])))));
            return fold;
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum specimen %s: its Idle frame 0 could not be read; sent in its bind pose", modelId);
            return null;
        }
    }

    @Nullable
    private static JsonObject json(@Nullable String name) {
        if (name == null) {
            return null;
        }
        CommonAsset common = CommonAssetRegistry.getByName(name);
        if (common == null) {
            return null;
        }
        byte[] bytes = common.getBlob().join();
        return bytes == null ? null : JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    // ------------------------------------------------------------------------------------------------ the root chain

    /**
     * The root chain: from the model's single root, down while a node has exactly one child and draws no shape of its
     * own; the node it stops at is the last of the chain and everything drawn hangs under it. The editor
     * ({@code model.js rootChain}) walks the same chain.
     */
    @Nonnull
    public static Fold compute(@Nonnull JsonObject model, @Nonnull JsonObject clip) {
        JsonArray roots = model.has("nodes") && model.get("nodes").isJsonArray() ? model.getAsJsonArray("nodes") : new JsonArray();
        if (roots.size() != 1) {
            return Fold.NONE;
        }
        JsonObject anims = clip.has("nodeAnimations") && clip.get("nodeAnimations").isJsonObject() ? clip.getAsJsonObject("nodeAnimations") : new JsonObject();
        double[] centre0 = {0, 0, 0};
        double[] centre1 = {0, 0, 0};
        double[] rot0 = {0, 0, 0, 1};
        double[] rot1 = {0, 0, 0, 1};
        JsonObject node = roots.get(0).getAsJsonObject();
        for (int depth = 0; depth < 64; depth++) {
            String name = node.has("name") ? node.get("name").getAsString() : "";
            JsonObject track = anims.has(name) && anims.get(name).isJsonObject() ? anims.getAsJsonObject(name) : null;
            double[] position = vec(node.get("position"));
            double[] orientation = quat(node.get("orientation"));
            double[] dp = track == null ? new double[3] : frame0Position(track.get("position"));
            double[] dq = track == null ? new double[] {0, 0, 0, 1} : frame0Orientation(track.get("orientation"));
            // as model.js buildSurfaces: pivot = parentCentre + parentRot * (position + delta); rot = parentRot * orientation * delta
            double[] pivot0 = add(centre0, rotate(rot0, position));
            double[] pivot1 = add(centre1, rotate(rot1, add(position, dp)));
            rot0 = qmul(rot0, orientation);
            rot1 = qmul(rot1, qmul(orientation, dq));
            JsonObject shape = node.has("shape") && node.get("shape").isJsonObject() ? node.getAsJsonObject("shape") : new JsonObject();
            String type = shape.has("type") ? shape.get("type").getAsString() : "none";
            JsonArray children = node.has("children") && node.get("children").isJsonArray() ? node.getAsJsonArray("children") : new JsonArray();
            if (children.size() != 1 || "box".equals(type) || "quad".equals(type)) {
                // The last of the chain: everything below it is rigid with its frame (pivot, rot).
                double[] d = qmul(rot1, qconj(rot0));
                return new Fold(name, qnorm(d), pivot1, pivot0);
            }
            double[] offset = vec(shape.get("offset"));
            centre0 = add(pivot0, rotate(rot0, offset));
            centre1 = add(pivot1, rotate(rot1, offset));
            node = children.get(0).getAsJsonObject();
        }
        return Fold.NONE;
    }

    /** Frame 0 of a track as the editor samples it (model.js samplePose at 0): the key at time 0, else the wrap from the last key. */
    @Nonnull
    private static double[] frame0Position(@Nullable JsonElement keys) {
        JsonObject key = key0(keys);
        return key == null ? new double[3] : vec(key.get("delta"));
    }

    @Nonnull
    private static double[] frame0Orientation(@Nullable JsonElement keys) {
        JsonObject key = key0(keys);
        return key == null ? new double[] {0, 0, 0, 1} : quat(key.get("delta"));
    }

    /**
     * The key in force at frame 0: the earliest key when it is at time 0 or before. A track whose first key is later
     * is interpolated in the editor from the last key across the loop; the root chains of the shipped specimens are
     * keyed at 0, so such a track is read at its first key (logged by the caller only through the turn it gives).
     */
    @Nullable
    private static JsonObject key0(@Nullable JsonElement keys) {
        if (keys == null || !keys.isJsonArray() || keys.getAsJsonArray().isEmpty()) {
            return null;
        }
        JsonObject best = null;
        double bestTime = Double.MAX_VALUE;
        for (JsonElement element : keys.getAsJsonArray()) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject key = element.getAsJsonObject();
            double time = key.has("time") ? key.get("time").getAsDouble() : 0;
            if (time < bestTime) {
                bestTime = time;
                best = key;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------------------------------------ the conversion

    /**
     * The one conversion. Stored (pitch, yaw, roll) degrees at a position (blocks) and scale, drawn by the editor as
     * {@code T(pos) R(stored) H S M} with {@code M} the root chain's frame-0 frame, becomes the angles and position
     * that draw the same with the bind frame {@code M0}: {@code R' = R H D H^-1}, {@code pos' = pos + R H k (a - D b)}
     * ({@code H} = the half turn, {@code k} = scale / 64, {@code D}, {@code a}, {@code b} of the fold).
     */
    @Nonnull
    public static Sent convert(float pitch, float yaw, float roll, double x, double y, double z, float scale, @Nonnull Fold fold) {
        if (fold.none()) {
            return new Sent(pitch, yaw, roll, x, y, z);
        }
        double[][] r = euler(pitch, yaw, roll);
        double[][] h = rotY(Math.PI);
        double[][] rh = mul(r, h);
        double[][] dm = matrix(fold.d());
        double[][] rPrime = mul(mul(rh, dm), transpose(h));
        double k = scale / 64.0;
        double[] db = apply(dm, fold.b());
        double[] shift = apply(rh, new double[] {k * (fold.a()[0] - db[0]), k * (fold.a()[1] - db[1]), k * (fold.a()[2] - db[2])});
        double[] angles = decompose(rPrime);
        return new Sent((float) angles[0], (float) angles[1], (float) angles[2], x + shift[0], y + shift[1], z + shift[2]);
    }

    /** {@code Ry(yaw) Rx(pitch) Rz(roll)}, degrees. */
    @Nonnull
    public static double[][] euler(double pitch, double yaw, double roll) {
        return mul(mul(rotY(Math.toRadians(yaw)), rotX(Math.toRadians(pitch))), rotZ(Math.toRadians(roll)));
    }

    /** The (pitch, yaw, roll) degrees of {@code Ry Rx Rz}; pitch in [-90, 90], yaw in [0, 360). */
    @Nonnull
    public static double[] decompose(@Nonnull double[][] m) {
        double sp = Math.max(-1, Math.min(1, -m[1][2]));
        double pitch = Math.asin(sp);
        double yaw;
        double roll;
        if (Math.abs(sp) < 0.9999999) {
            yaw = Math.atan2(m[0][2], m[2][2]);
            roll = Math.atan2(m[1][0], m[1][1]);
        } else {
            // gimbal: only yaw - roll (pitch +90) or yaw + roll (pitch -90) is defined; roll 0
            roll = 0;
            yaw = Math.atan2(-m[2][0], m[0][0]);
        }
        double yawDeg = Math.toDegrees(yaw);
        yawDeg = ((yawDeg % 360.0) + 360.0) % 360.0;
        return new double[] {Math.toDegrees(pitch), yawDeg, Math.toDegrees(roll)};
    }

    // ------------------------------------------------------------------------------------------------ small math

    static double[][] rotX(double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new double[][] {{1, 0, 0}, {0, c, -s}, {0, s, c}};
    }

    static double[][] rotY(double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new double[][] {{c, 0, s}, {0, 1, 0}, {-s, 0, c}};
    }

    static double[][] rotZ(double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new double[][] {{c, -s, 0}, {s, c, 0}, {0, 0, 1}};
    }

    static double[][] mul(double[][] a, double[][] b) {
        double[][] out = new double[3][3];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                out[i][j] = a[i][0] * b[0][j] + a[i][1] * b[1][j] + a[i][2] * b[2][j];
            }
        }
        return out;
    }

    static double[][] transpose(double[][] a) {
        return new double[][] {{a[0][0], a[1][0], a[2][0]}, {a[0][1], a[1][1], a[2][1]}, {a[0][2], a[1][2], a[2][2]}};
    }

    static double[] apply(double[][] m, double[] v) {
        return new double[] {m[0][0] * v[0] + m[0][1] * v[1] + m[0][2] * v[2], m[1][0] * v[0] + m[1][1] * v[1] + m[1][2] * v[2],
            m[2][0] * v[0] + m[2][1] * v[1] + m[2][2] * v[2]};
    }

    static double[][] matrix(double[] q) {
        double x = q[0], y = q[1], z = q[2], w = q[3];
        return new double[][] {
            {1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)},
            {2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)},
            {2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)}};
    }

    static double[] qmul(double[] a, double[] b) {
        return new double[] {
            a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
            a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
            a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
            a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]};
    }

    static double[] qconj(double[] q) {
        return new double[] {-q[0], -q[1], -q[2], q[3]};
    }

    static double[] qnorm(double[] q) {
        double n = Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
        return n < 1e-12 ? new double[] {0, 0, 0, 1} : new double[] {q[0] / n, q[1] / n, q[2] / n, q[3] / n};
    }

    static double[] rotate(double[] q, double[] v) {
        return apply(matrix(q), v);
    }

    private static double[] add(double[] a, double[] b) {
        return new double[] {a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    private static double[] vec(@Nullable JsonElement e) {
        if (e == null || !e.isJsonObject()) {
            return new double[3];
        }
        JsonObject o = e.getAsJsonObject();
        return new double[] {num(o, "x", 0), num(o, "y", 0), num(o, "z", 0)};
    }

    private static double[] quat(@Nullable JsonElement e) {
        if (e == null || !e.isJsonObject()) {
            return new double[] {0, 0, 0, 1};
        }
        JsonObject o = e.getAsJsonObject();
        return qnorm(new double[] {num(o, "x", 0), num(o, "y", 0), num(o, "z", 0), num(o, "w", 1)});
    }

    private static double num(JsonObject o, String key, double fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsDouble() : fallback;
    }
}
