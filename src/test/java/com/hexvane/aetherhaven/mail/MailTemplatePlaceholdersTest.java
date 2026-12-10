package com.hexvane.aetherhaven.mail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.FormattedMessage;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemTranslationProperties;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.bson.BsonDocument;
import com.hypixel.hytale.assetstore.AssetStore;
import com.hypixel.hytale.assetstore.AssetUpdateQuery;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.event.EventBus;
import com.hypixel.hytale.event.IEventBus;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Every letter's subject and body are filled from the delivered letter's params. A placeholder the mailbox does not
 * supply is shown to the player as raw text, and so is an item name that takes arguments of its own: a birthday
 * letter naming a recipe page read "Recipe: {itemName}" until the gift name carried the item's name arguments.
 */
@Tag("mail")
class MailTemplatePlaceholdersTest {
    private static final Path LETTERS = Path.of("src/main/resources/Server/Aetherhaven/Mail/Letters");
    private static final Path LANG = Path.of("src/main/resources/Server/Languages/en-US");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\w+)");
    private static Object previousItems;

    /** An empty item store, so the mailbox can look up a gift without a server. */
    private static final class Items extends AssetStore<String, Item, DefaultAssetMap<String, Item>> {
        private final EventBus events = new EventBus(false);
        Items(Config config) { super(config); }
        @Override protected IEventBus getEventBus() { return events; }
        @Override public void addFileMonitor(String pack, Path path) {}
        @Override public void removeFileMonitor(Path path) {}
        @Override protected void handleRemoveOrUpdate(Set<String> removed, Map<String, Item> updated, AssetUpdateQuery query) {}
        private static final class Config extends Builder<String, Item, DefaultAssetMap<String, Item>, Config> {
            Config() { super(String.class, Item.class, new DefaultAssetMap<>()); setPath("Items"); setCodec(Item.CODEC); setKeyFunction(Item::getId); }
            @Override public Items build() { return new Items(this); }
        }
    }

    @BeforeAll
    static void items() throws Exception {
        var field = Item.class.getDeclaredField("ASSET_STORE");
        field.setAccessible(true);
        previousItems = field.get(null);
        field.set(null, new Items.Config().build());
    }

    @AfterAll
    static void restoreItems() throws Exception {
        var field = Item.class.getDeclaredField("ASSET_STORE");
        field.setAccessible(true);
        field.set(null, previousItems);
    }

    private static Map<String, String> english() throws IOException {
        Map<String, String> lines = new HashMap<>();
        try (Stream<Path> files = Files.list(LANG)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".lang")).toList()) {
                String base = file.getFileName().toString().replace(".lang", "");
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    int eq = line.indexOf('=');
                    if (eq > 0 && !line.startsWith("#")) {
                        lines.put(base + "." + line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                    }
                }
            }
        }
        return lines;
    }

    private static List<MailLetter> letters() throws IOException {
        List<MailLetter> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(LETTERS)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    out.add(new Gson().fromJson(in, MailLetter.class));
                }
            }
        }
        return out;
    }

    private static Set<String> placeholders(String text) {
        Set<String> names = new TreeSet<>();
        Matcher m = PLACEHOLDER.matcher(text);
        while (m.find()) {
            names.add(m.group(1));
        }
        return names;
    }

    /** What the mailbox really fills in, read from the message it builds for a delivered letter with every param. */
    private static Set<String> suppliedBodyParams(MailLetter letter) {
        TownMail.Box box = new TownMail.Box();
        TownMail.Entry entry = box.deliver(new MailPolicy.Delivery(letter, null,
            Map.of("villager", "Aetherhaven_Innkeeper", "gift", "No_Such_Item_For_Test")), -1L);
        FormattedMessage body = MailboxPage.body(letter, entry, "Testhaven").getFormattedMessage();
        Set<String> names = new TreeSet<>();
        if (body.params != null) names.addAll(body.params.keySet());
        if (body.messageParams != null) names.addAll(body.messageParams.keySet());
        return names;
    }

    @Test
    void everyLetterPlaceholderIsSuppliedByTheMailbox() throws IOException {
        Map<String, String> lang = english();
        List<MailLetter> letters = letters();
        assertFalse(letters.isEmpty());
        List<String> problems = new ArrayList<>();
        for (MailLetter letter : letters) {
            String subject = lang.get(letter.subjectLangKey());
            String body = lang.get(letter.bodyLangKey());
            if (subject == null) problems.add(letter.id() + ": no English subject " + letter.subjectLangKey());
            if (body == null) problems.add(letter.id() + ": no English body " + letter.bodyLangKey());
            if (subject != null) {
                Set<String> missing = placeholders(subject);
                missing.remove("town");
                if (!missing.isEmpty()) problems.add(letter.id() + " subject needs " + missing);
            }
            if (body != null) {
                Set<String> missing = placeholders(body);
                missing.removeAll(suppliedBodyParams(letter));
                if (!missing.isEmpty()) problems.add(letter.id() + " body needs " + missing);
            }
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    @Test
    void everyBirthdayLetterNamesItsGift() throws IOException {
        Map<String, String> lang = english();
        int birthdays = 0;
        for (MailLetter letter : letters()) {
            if (letter.trigger() == null || !MailPolicy.VILLAGER_BIRTHDAY.equals(letter.trigger().type())) continue;
            birthdays++;
            assertTrue(placeholders(lang.get(letter.bodyLangKey())).contains("gift"), letter.id() + " should name the gift");
            assertTrue(suppliedBodyParams(letter).contains("gift"), letter.id());
        }
        assertTrue(birthdays >= 3, "birthday letters found: " + birthdays);
    }

    @Test
    void aRecipeGiftCarriesTheNameOfWhatItTeaches() throws Exception {
        // The game's own recipe page, as shipped in 0.8: its name is "Recipe: {itemName}".
        var properties = ItemTranslationProperties.CODEC.decode(BsonDocument.parse("""
            {"Name": "server.items.RecipeItem.name",
             "NameArguments": {"itemName": "server.items.Food_Pie_Meat.name"},
             "Description": "server.items.Recipe_Food_Pie_Meat.description"}
            """), new ExtraInfo());
        Item recipe = new Item("Recipe_Food_Pie_Meat");
        var field = Item.class.getDeclaredField("translationProperties");
        field.setAccessible(true);
        field.set(recipe, properties);
        assertNotNull(recipe);
        FormattedMessage name = MailboxPage.itemName(recipe).getFormattedMessage();
        assertEquals("server.items.RecipeItem.name", name.messageId);
        assertNotNull(name.messageParams, "the recipe name lost its {itemName} argument");
        assertEquals("server.items.Food_Pie_Meat.name", name.messageParams.get("itemName").messageId);
        assertEquals(MailService.LANG + "page.giftFallback", MailboxPage.itemName(null).getFormattedMessage().messageId);

        // Corin's birthday letter as the owner received it, read through the mailbox's own body.
        MailLetter corin = letters().stream().filter(l -> "birthday_innkeeper".equals(l.id())).findFirst().orElseThrow();
        TownMail.Entry entry = new TownMail.Box().deliver(new MailPolicy.Delivery(corin, null,
            Map.of("villager", "Aetherhaven_Innkeeper", "gift", "Recipe_Food_Pie_Meat")), -1L);
        FormattedMessage body = MailboxPage.body(corin, entry, "Testhaven", id -> "Recipe_Food_Pie_Meat".equals(id) ? recipe : null).getFormattedMessage();
        FormattedMessage gift = body.messageParams.get("gift");
        assertEquals("server.items.RecipeItem.name", gift.messageId);
        assertNotNull(gift.messageParams, "Corin's letter would read \"Recipe: {itemName}\"");
        assertEquals("server.items.Food_Pie_Meat.name", gift.messageParams.get("itemName").messageId);
    }
}
