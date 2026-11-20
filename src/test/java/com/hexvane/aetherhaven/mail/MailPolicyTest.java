package com.hexvane.aetherhaven.mail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class MailPolicyTest {
    private static final Path LETTERS = Path.of("src/main/resources/Server/Aetherhaven/Mail/Letters");
    private static final Path LANG = Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_mail.lang");

    private static MailPolicy.Morning morning(String season, int day, int level, Map<String, Integer> rep, List<MailPolicy.Birthday> birthdays) {
        return new MailPolicy.Morning(season, day, 1L, level, rep, birthdays);
    }

    private static List<String> ids(List<MailPolicy.Delivery> due) {
        List<String> out = new ArrayList<>();
        for (MailPolicy.Delivery d : due) {
            out.add(d.letter().id());
        }
        return out;
    }

    @Test
    void welcomeComesFirstAndOnlyOnce() {
        List<MailLetter> letters = List.of(
            MailLetter.of("level2", "Aetherhaven_Elder_Lyren", MailLetter.Trigger.townLevel(2)),
            MailLetter.of("welcome", "Aetherhaven_Elder_Lyren", MailLetter.Trigger.welcome()).withGift("Aetherhaven_Gold_Coin", 1, 10)
        );
        TownMail.Box box = new TownMail().box("p");
        List<MailPolicy.Delivery> due = MailPolicy.dueInTheMorning(letters, morning("spring", 4, 2, Map.of(), List.of()), box::wasSent);
        assertEquals(List.of("welcome", "level2"), ids(due));
        for (MailPolicy.Delivery d : due) {
            box.deliver(d, -5L);
        }
        assertTrue(MailPolicy.dueInTheMorning(letters, morning("spring", 5, 3, Map.of(), List.of()), box::wasSent).isEmpty());
        assertFalse(box.letters().get(0).isClaimed(), "a letter with a gift starts unclaimed");
        assertTrue(box.letters().get(1).isClaimed(), "a letter with nothing enclosed has nothing to claim");
    }

    @Test
    void reputationAndTownLevelWaitForTheirThreshold() {
        List<MailLetter> letters = List.of(
            MailLetter.of("rep", "Aetherhaven_Chef", MailLetter.Trigger.reputation("Aetherhaven_Chef", 25)),
            MailLetter.of("lvl", "Aetherhaven_Builder", MailLetter.Trigger.townLevel(3))
        );
        assertTrue(MailPolicy.dueInTheMorning(letters, morning("summer", 2, 2, Map.of("Aetherhaven_Chef", 24), List.of()), k -> false).isEmpty());
        assertEquals(
            List.of("rep", "lvl"),
            ids(MailPolicy.dueInTheMorning(letters, morning("summer", 2, 3, Map.of("Aetherhaven_Chef", 25), List.of()), k -> false))
        );
    }

    @Test
    void seasonDayLettersComeBackEveryYear() {
        MailLetter spring = MailLetter.of("spring1", "Aetherhaven_Priestess", MailLetter.Trigger.seasonDay("spring", 1));
        assertFalse(spring.once());
        List<MailPolicy.Delivery> due = MailPolicy.dueInTheMorning(List.of(spring), morning("Spring", 1, 1, Map.of(), List.of()), k -> false);
        assertEquals(1, due.size());
        assertEquals("spring1@1", due.get(0).key());
        assertTrue(MailPolicy.dueInTheMorning(List.of(spring), morning("spring", 2, 1, Map.of(), List.of()), k -> false).isEmpty());
        assertTrue(MailPolicy.dueInTheMorning(List.of(spring), morning("summer", 1, 1, Map.of(), List.of()), k -> false).isEmpty());
    }

    @Test
    void birthdayReminderComesTheDayBeforeAndNamesALovedThing() {
        MailLetter general = MailLetter.of("bday", "Aetherhaven_Innkeeper", MailLetter.Trigger.villagerBirthday(null));
        MailLetter lyren = MailLetter.of("bdayLyren", "Aetherhaven_Warehouse_Manager", MailLetter.Trigger.villagerBirthday("Aetherhaven_Elder_Lyren"));
        List<MailLetter> letters = List.of(general, lyren);
        List<MailPolicy.Birthday> birthdays = List.of(
            new MailPolicy.Birthday("Aetherhaven_Chef", "Winter", 5, "Food_Pie_Apple"),
            new MailPolicy.Birthday("Aetherhaven_Elder_Lyren", "Spring", 1, "Tool_Map")
        );
        List<MailPolicy.Delivery> due = MailPolicy.dueInTheMorning(letters, morning("winter", 4, 1, Map.of(), birthdays), k -> false);
        assertEquals(1, due.size());
        assertEquals("bday", due.get(0).letter().id());
        assertEquals("Aetherhaven_Chef", due.get(0).params().get("villager"));
        assertEquals("Food_Pie_Apple", due.get(0).params().get("gift"));
        List<MailPolicy.Delivery> wrap = MailPolicy.dueInTheMorning(letters, morning("winter", 28, 1, Map.of(), birthdays), k -> false);
        assertEquals(List.of("bdayLyren"), ids(wrap), "the last day of winter is the day before Spring 1, and a written reminder wins");
        assertTrue(MailPolicy.dueInTheMorning(letters, morning("winter", 5, 1, Map.of(), birthdays), k -> false).isEmpty());
    }

    @Test
    void eventLettersMatchTypeAndData() {
        MailLetter clean = MailLetter.of("clean", "Aetherhaven_Monster_Hunter", MailLetter.Trigger.event("lockpick.opened", Map.of("clean", "true")));
        assertTrue(MailPolicy.eventMatches(clean, "lockpick.opened", Map.of("clean", "true", "tier", "iron")));
        assertFalse(MailPolicy.eventMatches(clean, "lockpick.opened", Map.of("clean", "false")));
        assertFalse(MailPolicy.eventMatches(clean, "lots.sold", Map.of("clean", "true")));
        TownMail.Box box = new TownMail().box("p");
        List<MailPolicy.Delivery> due = MailPolicy.dueForEvent(List.of(clean), "lockpick.opened", Map.of("clean", "true"), 1, box::wasSent);
        assertEquals(1, due.size());
        box.deliver(due.get(0), -1L);
        assertTrue(MailPolicy.dueForEvent(List.of(clean), "lockpick.opened", Map.of("clean", "true"), 1, box::wasSent).isEmpty());
    }

    /**
     * A town with fewer than four residents can be founded and dissolved for nothing, and a new town remembers no
     * letters. So nothing such a town can trigger may pay: gifts wait for level 2, and are not lost.
     */
    @Test
    void aTownThatCanBeThrownAwayIsSentNoGifts() {
        MailLetter welcome = MailLetter.of("welcome", "Aetherhaven_Elder_Lyren", MailLetter.Trigger.welcome()).withGift("Food_Bread", 1, 10);
        MailLetter season = MailLetter.of("spring1", "Aetherhaven_Priestess", MailLetter.Trigger.seasonDay("spring", 1)).withGift("Food_Bread", 3, 0);
        MailLetter rep = MailLetter.of("rep", "Aetherhaven_Chef", MailLetter.Trigger.reputation("Aetherhaven_Chef", 25)).withGift("Food_Bread", 2, 0);
        MailLetter bday = MailLetter.of("bday", "Aetherhaven_Innkeeper", MailLetter.Trigger.villagerBirthday(null)).withGift("Food_Bread", 1, 0);
        MailLetter plain = MailLetter.of("plain", "Aetherhaven_Bard", MailLetter.Trigger.seasonDay("spring", 1));
        MailLetter event = MailLetter.of("clean", "Aetherhaven_Monster_Hunter", MailLetter.Trigger.event("lockpick.opened", Map.of())).withGift("Food_Bread", 1, 10);
        MailLetter note = MailLetter.of("note", "Aetherhaven_Builder", MailLetter.Trigger.event("lockpick.opened", Map.of()));
        List<MailLetter> letters = List.of(welcome, season, rep, bday, plain, event, note);
        Map<String, Integer> friends = Map.of("Aetherhaven_Chef", 30);
        List<MailPolicy.Birthday> birthdays = List.of(new MailPolicy.Birthday("Aetherhaven_Chef", "spring", 2, "Food_Pie_Apple"));

        // Every founding of a new town starts from an empty box: none of these rounds may enclose anything.
        for (int founding = 0; founding < 3; founding++) {
            TownMail.Box box = new TownMail().box("p");
            List<MailPolicy.Delivery> morning = MailPolicy.dueInTheMorning(letters, morning("spring", 1, 1, friends, birthdays), box::wasSent);
            assertEquals(List.of("plain"), ids(morning), "a level 1 town gets only letters with nothing enclosed");
            List<MailPolicy.Delivery> onEvent = MailPolicy.dueForEvent(letters, "lockpick.opened", Map.of(), 1, box::wasSent);
            assertEquals(List.of("note"), ids(onEvent));
            for (MailPolicy.Delivery d : morning) {
                box.deliver(d, -5L);
            }
            for (MailPolicy.Delivery d : onEvent) {
                box.deliver(d, -5L);
            }
            for (TownMail.Entry entry : box.letters()) {
                assertTrue(entry.isClaimed(), entry.letterId() + " has nothing to take");
            }
            assertFalse(box.wasSent("welcome"), "a gift that waited is not remembered as sent");
            assertFalse(box.wasSent("clean"));

            // The same box once the town is a village: the gifts that waited arrive, once.
            assertEquals(
                List.of("welcome", "spring1", "rep", "bday"),
                ids(MailPolicy.dueInTheMorning(letters, morning("spring", 1, MailPolicy.GIFT_TOWN_LEVEL, friends, birthdays), box::wasSent))
            );
            assertEquals(
                List.of("clean"),
                ids(MailPolicy.dueForEvent(letters, "lockpick.opened", Map.of(), MailPolicy.GIFT_TOWN_LEVEL, box::wasSent))
            );
        }
        assertFalse(MailPolicy.mayDeliver(welcome, 1));
        assertTrue(MailPolicy.mayDeliver(welcome, 2));
        assertTrue(MailPolicy.mayDeliver(plain, 1));
    }

    @Test
    void capDropsOldestReadAndClaimedFirstAndKeepsGifts() {
        List<TownMail.Entry> letters = new ArrayList<>();
        letters.add(TownMail.Entry.of(1, "gift", -10, true, false));
        for (int i = 2; i <= 50; i++) {
            letters.add(TownMail.Entry.of(i, "l" + i, -10 + i, i % 2 == 0, true));
        }
        letters.add(TownMail.Entry.of(51, "new", 50, false, true));
        assertEquals(1, MailPolicy.trim(letters, MailPolicy.MAX_LETTERS));
        assertEquals(50, letters.size());
        assertEquals(1, letters.get(0).number(), "the unclaimed gift stays");
        assertNull(find(letters, 2), "the oldest read and claimed letter went");
        assertNotNull(find(letters, 3), "an unread letter stays while read ones remain");

        TownMail.Box box = new TownMail().box("p");
        MailLetter plain = MailLetter.of("plain", "Aetherhaven_Elder_Lyren", MailLetter.Trigger.event("x", Map.of())).withOnce(false);
        for (int i = 0; i < 60; i++) {
            box.deliver(new MailPolicy.Delivery(plain, null, Map.of()), i);
        }
        assertEquals(MailPolicy.MAX_LETTERS, box.letters().size());
    }

    private static TownMail.Entry find(List<TownMail.Entry> letters, int number) {
        for (TownMail.Entry e : letters) {
            if (e.number() == number) {
                return e;
            }
        }
        return null;
    }

    @Test
    void mailboxSurvivesASaveAndLoad() {
        TownMail mail = new TownMail();
        TownMail.Box box = mail.box("11111111-2222-3333-4444-555555555555");
        MailLetter bday = MailLetter.of("bday", "Aetherhaven_Innkeeper", MailLetter.Trigger.villagerBirthday(null)).withGift("Food_Bread", 2, 0);
        box.deliver(new MailPolicy.Delivery(bday, "bday@Aetherhaven_Chef@1", Map.of("villager", "Aetherhaven_Chef")), -42L);
        box.setLastRoundDay(-42L);
        box.letters().get(0).setRead(true);
        Gson gson = new Gson();
        TownMail loaded = gson.fromJson(gson.toJson(mail), TownMail.class);
        TownMail.Box back = loaded.peekBox("11111111-2222-3333-4444-555555555555");
        assertNotNull(back);
        assertEquals(1, back.letters().size());
        TownMail.Entry entry = back.letters().get(0);
        assertEquals("bday", entry.letterId());
        assertEquals(-42L, entry.day());
        assertTrue(entry.isRead());
        assertFalse(entry.isClaimed());
        assertEquals("Aetherhaven_Chef", entry.params().get("villager"));
        assertEquals(-42L, back.lastRoundDay());
        assertTrue(back.wasSent("bday@Aetherhaven_Chef@1"));
        assertEquals(2, back.deliver(new MailPolicy.Delivery(bday, null, Map.of()), -41L).number(), "numbers keep counting after a load");
        TownMail empty = gson.fromJson("{}", TownMail.class);
        assertNull(empty.peekBox("x"));
        assertTrue(empty.box("x").letters().isEmpty());
        assertNull(empty.box("x").lastRoundDay());
    }

    @Test
    void shippedLettersAreValidAndHaveText() throws IOException {
        Set<String> keys = new HashSet<>();
        for (String line : Files.readAllLines(LANG, StandardCharsets.UTF_8)) {
            int eq = line.indexOf('=');
            if (eq > 0 && !line.startsWith("#")) {
                keys.add("aetherhaven_mail." + line.substring(0, eq).trim());
                String text = line.substring(eq + 1);
                assertFalse(text.contains(" - ") || text.contains("—") || text.contains("–"), "no dashes as pauses: " + line);
            }
        }
        List<MailLetter> letters = new ArrayList<>();
        Set<String> triggers = new HashSet<>();
        try (Stream<Path> files = Files.list(LETTERS)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                MailLetter letter = new Gson().fromJson(Files.readString(file, StandardCharsets.UTF_8), MailLetter.class);
                assertNull(letter.problem(), file + ": " + letter.problem());
                assertEquals(file.getFileName().toString(), letter.id() + ".json");
                assertTrue(keys.contains(letter.subjectLangKey()), letter.subjectLangKey());
                assertTrue(keys.contains(letter.bodyLangKey()), letter.bodyLangKey());
                assertTrue(letter.sender().startsWith("Aetherhaven_"), letter.sender());
                assertTrue(letter.goldCoins() % 5 == 0, letter.id() + " gold is a multiple of five");
                assertFalse(
                    MailPolicy.WELCOME.equals(letter.trigger().type()) && letter.hasAttachments(),
                    letter.id() + ": a welcome letter encloses nothing, or it would wait for a village"
                );
                letters.add(letter);
                triggers.add(letter.trigger().type());
            }
        }
        assertTrue(letters.size() >= 18, "at least 18 letters, found " + letters.size());
        assertEquals(
            Set.of(MailPolicy.WELCOME, MailPolicy.REPUTATION, MailPolicy.TOWN_LEVEL, MailPolicy.SEASON_DAY, MailPolicy.VILLAGER_BIRTHDAY, MailPolicy.EVENT),
            triggers
        );
        MailLetter welcome = letters.stream().filter(l -> l.id().equals("welcome_lyren")).findFirst().orElseThrow();
        assertEquals("Aetherhaven_Elder_Lyren", welcome.sender());
        assertEquals(0, welcome.goldCoins(), "a new town costs nothing, so its welcome encloses nothing");
        assertTrue(keys.contains("aetherhaven_mail.items.Aetherhaven_Mailbox.hint"));
        assertTrue(Files.readString(LANG).contains("{key}"));
    }
}
