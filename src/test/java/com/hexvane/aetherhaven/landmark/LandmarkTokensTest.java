package com.hexvane.aetherhaven.landmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hypixel.hytale.protocol.FormattedMessage;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.util.MessageUtil;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The landmark text tokens (design 14.5): the words chosen, and a shipped line rendered with them by the server's
 * own formatter. The client formats lines itself. The tokens are plain camel case names ({@code landmarkName}), like
 * the parameters the server already sends in vanilla messages ({@code {worldName}}), because whether the client fills a
 * dotted name sent by the server is not established.
 */
@Tag("curiosities")
class LandmarkTokensTest {
    static final Path LANG = Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_landmarkquests.lang");

    static Properties lang() throws Exception {
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(LANG, StandardCharsets.UTF_8)) {
            p.load(r);
        }
        return p;
    }

    @Test
    void eightDirectionsWithNorthAsMinusZ() {
        assertEquals("north", LandmarkTokens.direction(0, -100));
        assertEquals("east", LandmarkTokens.direction(100, 0));
        assertEquals("south", LandmarkTokens.direction(0, 100));
        assertEquals("west", LandmarkTokens.direction(-100, 0));
        assertEquals("northEast", LandmarkTokens.direction(70, -70));
        assertEquals("southWest", LandmarkTokens.direction(-70, 70));
        assertEquals("north", LandmarkTokens.direction(30, -100), "within 22.5 degrees of north");
        assertEquals("here", LandmarkTokens.direction(0.2, 0.3));
    }

    @Test
    void distanceIsRoundedToFiftyAndNeverZero() {
        assertEquals(200, LandmarkTokens.roundedDistance(0, 210));
        assertEquals(250, LandmarkTokens.roundedDistance(0, 230));
        assertEquals(50, LandmarkTokens.roundedDistance(3, 4));
        assertEquals(500, LandmarkTokens.roundedDistance(300, 400));
    }

    @Test
    void everyDirectionWordIsInTheLangFile() throws Exception {
        Properties p = lang();
        for (String d : LandmarkTokens.DIRECTIONS) {
            assertNotNull(p.getProperty("direction." + d), d);
        }
        assertNotNull(p.getProperty("direction.here"));
        assertNotNull(p.getProperty("unknownPlace"));
        assertNotNull(p.getProperty("marker.quest"));
    }

    @Test
    void applySetsTheThreeTokens() {
        // A landmark 300 blocks north east of the speaker, more or less.
        Message m = LandmarkTokens.apply(Message.translation("x.line"), "aetherhaven_landmarks.type.quartzite_outpost_001.name",
            212, -212, 0, 0);
        FormattedMessage f = m.getFormattedMessage();
        assertEquals("aetherhaven_landmarks.type.quartzite_outpost_001.name", f.messageParams.get(LandmarkTokens.NAME).messageId);
        assertEquals("aetherhaven_landmarkquests.direction.northEast", f.messageParams.get(LandmarkTokens.DIRECTION).messageId);
        assertEquals("300", MessageUtil.formatText("{" + LandmarkTokens.DISTANCE + "}", f.params, null));
        FormattedMessage unknown = LandmarkTokens.applyUnknown(Message.translation("x.line")).getFormattedMessage();
        assertEquals(LandmarkTokens.UNKNOWN_PLACE_KEY, unknown.messageParams.get(LandmarkTokens.NAME).messageId);
    }

    @Test
    void aShippedLineRendersWithTheTokens() throws Exception {
        Properties p = lang();
        String line = p.getProperty("oldStones.offer.body");
        assertTrue(line.contains("{landmarkName}") && line.contains("{landmarkDirection}") && line.contains("{landmarkDistance}"));
        // The words the client would put in, resolved here as plain strings so the server formatter can show the result.
        Message resolved = Message.translation("aetherhaven_landmarkquests.oldStones.offer.body")
            .param(LandmarkTokens.NAME, "Twin Court Outpost")
            .param(LandmarkTokens.DIRECTION, p.getProperty("direction." + LandmarkTokens.direction(212, -212)))
            .param(LandmarkTokens.DISTANCE, Integer.toString(LandmarkTokens.roundedDistance(212, -212)));
        String out = MessageUtil.formatText(line, resolved.getFormattedMessage().params, null);
        assertEquals("There is an old stone fort about 300 blocks north east of here. Twin Court Outpost, the old maps call it. "
            + "The dead still walk its walls, and that is too close to town for my liking. Will you go and put them to rest?", out);
        String objective = MessageUtil.formatText(p.getProperty("oldStones.objective.find"), resolved.getFormattedMessage().params, null);
        assertEquals("Find Twin Court Outpost, about 300 blocks north east of town.", objective);
    }
}
