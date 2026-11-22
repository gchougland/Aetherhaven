package com.hexvane.aetherhaven.museum.show;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;

/**
 * p3-rotate: the specimen fold. The editor draws a specimen as {@code T(pos) R(stored) H S M1} (M1 = the root chain's
 * frame at Idle frame 0); the game is sent the static model, drawn {@code T(pos') R(sent) H S M0} (M0 = bind). For
 * every stored pose the two must put every point of the body at the same place.
 */
class SpecimenRestTest {
    /** Bluegill Idle frame 0 on the root chain (Assets 0.7.7), the whale's chain (Origin -> Pelvis at y 44). */
    private static final String MODEL = """
        {"nodes":[{"name":"Origin","position":{"x":0,"y":0,"z":0},"orientation":{"x":0,"y":0,"z":0,"w":1},"shape":{"type":"none","offset":{"x":0,"y":0,"z":0}},
          "children":[{"name":"Pelvis","position":{"x":0,"y":44,"z":0},"orientation":{"x":0,"y":0,"z":0,"w":1},"shape":{"type":"box","offset":{"x":0,"y":3,"z":-2}},
            "children":[{"name":"Tail","position":{"x":0,"y":0,"z":-60}},{"name":"Head","position":{"x":0,"y":5,"z":70}}]}]}]}
        """;
    private static final String CLIP = """
        {"duration":60,"nodeAnimations":{
          "Origin":{"position":[{"time":0,"delta":{"x":0,"y":0,"z":0}}],"orientation":[{"time":0,"delta":{"x":0,"y":0,"z":0,"w":1}}]},
          "Pelvis":{"position":[{"time":0,"delta":{"x":0,"y":-1,"z":0}}],
                    "orientation":[{"time":0,"delta":{"x":0.092296,"y":-0.092296,"z":-0.701057,"w":0.701057}},{"time":30,"delta":{"x":0.107567,"y":-0.107567,"z":-0.698877,"w":0.698877}}]},
          "Tail":{"orientation":[{"time":10,"delta":{"x":0,"y":-0.043619,"z":0,"w":0.999048}}]}}}
        """;

    private static SpecimenRest.Fold whaleFold() {
        return SpecimenRest.compute(JsonParser.parseString(MODEL).getAsJsonObject(), JsonParser.parseString(CLIP).getAsJsonObject());
    }

    @Test
    void theFoldIsThePelvisTurnAboutItsPivot() {
        SpecimenRest.Fold fold = whaleFold();
        assertEquals("Pelvis", fold.node());
        assertArrayEquals(new double[] {0, 44, 0}, fold.b(), 1e-9);
        assertArrayEquals(new double[] {0, 43, 0}, fold.a(), 1e-9);
        double angle = Math.toDegrees(2 * Math.acos(Math.abs(fold.d()[3])));
        assertEquals(91.0, angle, 0.5);
    }

    @Test
    void sentPoseDrawsEveryPointWhereTheEditorDrawsIt() {
        SpecimenRest.Fold fold = whaleFold();
        Random random = new Random(20261121L);
        double[][] locals = {{0, 0, 0}, {0, 10, 0}, {0, 0, -60}, {12, 5, 70}, {-30, -20, 15}};
        double worst = 0;
        for (int i = 0; i < 1200; i++) {
            float pitch = (float) (i < 100 ? (i % 2 == 0 ? 90 : -90) - (random.nextDouble() * 0.001) * (i % 4 < 2 ? 1 : -1) : random.nextDouble() * 720 - 360);
            float yaw = (float) (random.nextDouble() * 720 - 360);
            float roll = (float) (random.nextDouble() * 720 - 360);
            double x = random.nextDouble() * 200 - 100, y = random.nextDouble() * 200, z = random.nextDouble() * 200 - 100;
            float scale = (float) (0.05 + random.nextDouble() * 3);
            SpecimenRest.Sent sent = SpecimenRest.convert(pitch, yaw, roll, x, y, z, scale, fold);
            double[][] h = SpecimenRest.rotY(Math.PI);
            double[][] editor = SpecimenRest.mul(SpecimenRest.euler(pitch, yaw, roll), h);
            double[][] game = SpecimenRest.mul(SpecimenRest.euler(sent.pitch(), sent.yaw(), sent.roll()), h);
            double[][] m1 = SpecimenRest.matrix(SpecimenRest.qmul(fold.d(), new double[] {0, 0, 0, 1}));
            double k = scale / 64.0;
            for (double[] local : locals) {
                // editor: frame 0 (the bind frame of the chain is identity here, so M1's rotation is D)
                double[] inModel1 = add(fold.a(), SpecimenRest.apply(m1, local));
                double[] inModel0 = add(fold.b(), local);
                double[] e = add(new double[] {x, y, z}, scaled(SpecimenRest.apply(editor, inModel1), k));
                double[] g = add(new double[] {sent.x(), sent.y(), sent.z()}, scaled(SpecimenRest.apply(game, inModel0), k));
                for (int c = 0; c < 3; c++) {
                    worst = Math.max(worst, Math.abs(e[c] - g[c]));
                }
            }
        }
        // the sent angles are floats (as Rotation3f carries them): about 1e-5 degrees on a body a few blocks long
        assertTrue(worst < 2e-4, "largest difference " + worst + " blocks");
    }

    @Test
    void noFoldSendsTheStoredNumbers() {
        SpecimenRest.Sent sent = SpecimenRest.convert(15f, 270f, -90f, 1, 2, 3, 0.7f, SpecimenRest.Fold.NONE);
        assertEquals(15f, sent.pitch());
        assertEquals(270f, sent.yaw());
        assertEquals(-90f, sent.roll());
        assertEquals(1, sent.x());
    }

    @Test
    void theDecompositionRoundTrips() {
        Random random = new Random(7);
        for (int i = 0; i < 1000; i++) {
            double p = random.nextDouble() * 178 - 89, y = random.nextDouble() * 360, r = random.nextDouble() * 360 - 180;
            double[] back = SpecimenRest.decompose(SpecimenRest.euler(p, y, r));
            assertEquals(p, back[0], 1e-7);
            assertEquals(0, Math.abs(((back[1] - y) % 360 + 540) % 360 - 180), 1e-7);
            assertEquals(r, back[2], 1e-7);
        }
    }

    /** His whale and catch-board poses (pitch 15, roll -90) hang belly down in the editor, and on their side as a bare bind pose. */
    @Test
    void hisSpecimenPosesHangBellyDownOnlyWithTheFold() {
        SpecimenRest.Fold fold = whaleFold();
        double[][] h = SpecimenRest.rotY(Math.PI);
        for (float yaw : new float[] {0f, 90f, 270f, 360f}) {
            double[][] r = SpecimenRest.mul(SpecimenRest.euler(15, yaw, -90), h);
            double[] upEditor = SpecimenRest.apply(r, SpecimenRest.apply(SpecimenRest.matrix(fold.d()), new double[] {0, 1, 0}));
            double[] upBind = SpecimenRest.apply(r, new double[] {0, 1, 0});
            assertTrue(upEditor[1] > 0.9, "editor: the back faces up " + upEditor[1]);
            assertTrue(Math.abs(upBind[1]) < 0.3, "bind pose with the same angles: on its side " + upBind[1]);
            SpecimenRest.Sent sent = SpecimenRest.convert(15f, yaw, -90f, 0, 0, 0, 0.67f, fold);
            double[] upSent = SpecimenRest.apply(SpecimenRest.mul(SpecimenRest.euler(sent.pitch(), sent.yaw(), sent.roll()), h), new double[] {0, 1, 0});
            assertTrue(upSent[1] > 0.9, "sent: the back faces up " + upSent[1]);
        }
    }

    /** The shipped specimen models with the game's own files, when the release assets are on this machine. */
    @Test
    void theShippedSpecimensFoldTheirPelvis() throws IOException {
        String appData = System.getenv("APPDATA");
        Path zip = appData == null ? null : Path.of(appData, "Hytale", "install", "release", "package", "game", "latest", "Assets.zip");
        assumeTrue(zip != null && Files.isRegularFile(zip), "release Assets.zip not installed");
        try (ZipFile file = new ZipFile(zip.toFile())) {
            JsonObject clip = read(file, "Common/NPC/Swimming_Wildlife/Bluegill/Animations/Default/Idle.blockyanim");
            for (String model : new String[] {"Common/NPC/Swimming_Wildlife/Whale_Humpback/Models/Model.blockymodel",
                "Common/NPC/Swimming_Beast/Shark_Hammerhead/Models/Model.blockymodel", "Common/NPC/Swimming_Beast/Snapjaw/Models/Model.blockymodel"}) {
                SpecimenRest.Fold fold = SpecimenRest.compute(read(file, model), clip);
                assertEquals("Pelvis", fold.node(), model);
                assertEquals(91.0, Math.toDegrees(2 * Math.acos(Math.abs(fold.d()[3]))), 0.5, model);
            }
        }
    }

    private static JsonObject read(ZipFile file, String name) throws IOException {
        ZipEntry entry = file.getEntry(name);
        assertNotNull(entry, name);
        return JsonParser.parseString(new String(file.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static double[] add(double[] a, double[] b) {
        return new double[] {a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    private static double[] scaled(double[] a, double k) {
        return new double[] {a[0] * k, a[1] * k, a[2] * k};
    }
}
