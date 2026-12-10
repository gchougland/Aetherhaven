package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.ui.PlayerTownJournalState;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * "Show total gold" in the journal settings: Auto / On / Off.
 *  On   = Aetherhaven's setting on (hudShowGold true): the coin row always shows. The default.
 *  Auto = Aetherhaven's setting on and the player is in hud-gold.properties ("auto"): the coin row only comes up
 *         at shops, shop spots, quest boards and plot signs, then fades (InfoHud.tickWorld -> coins).
 *  Off  = Aetherhaven's own setting off (hudShowGold false).
 * The HUD reads the saved setting every tick (InfoHud.update -> tick), so a new HUD state can't forget it.
 */
final class GoldMode {
    static final int AUTO = 1, ON = 2, OFF = 3;

    static final String CHECK = "#SettingsHudGoldCheck #CheckBox.Value";
    static final String ROW = "#SettingsHudGoldRow #AFGoldWords ";
    static final String[] IDS = {"#AFGoldAuto", "#AFGoldOn", "#AFGoldOff"};
    static final String[] ACTIONS = {"AFGoldAuto", "AFGoldOn", "AFGoldOff"};
    static final String WORD_ON = "#f3e5c5";
    static final String WORD_OFF = "#8a7f64";

    /** the mode each live HUD state was last drawn with */
    private static final Map<InfoHud.St, Integer> SEEN = Collections.synchronizedMap(new WeakHashMap<>());
    /** players who picked Auto */
    private static final Set<UUID> AUTO_PLAYERS = ConcurrentHashMap.newKeySet();
    /** pages that bring the coin row up in Auto (by class simple name; any page with "Shop" or "QuestBoard" in it also does) */
    private static final Set<String> AUTO_PAGES = Set.of("ShopSpotBuyPage", "TreasuryPage", "PropShopPage", "PlotConstructionPage",
            "PlotCraftingPage", "ProductionStorageUnlocksPage", "JewelryCraftingPage", "JewelryAppraisalPage", "BlacksmithRepairPage",
            "TownExpansionPage", "CharterAmendmentsPage");
    private static volatile boolean loaded;
    private static volatile Path file;

    private GoldMode() {}

    // ---------------------------------------------------------------- the HUD

    static boolean want(InfoHud.St st) {
        Integer m = SEEN.get(st);
        return m == null ? st.wantGold : m != OFF;
    }

    static boolean shown(InfoHud.St st) {
        Integer m = SEEN.get(st);
        return (m != null && m == ON) || st.rowShown;
    }

    static UICommandBuilder set(UICommandBuilder ui, String sel, boolean v, InfoHud.St st) {
        Integer m = st == null ? null : SEEN.get(st);
        if (m != null && sel != null) {
            if (sel.equals("#GoldRow.Visible")) {
                if (m == ON) v = true;
                else if (m == OFF) v = false;
            } else if (sel.equals("#GoldRightContent.Visible") && m == ON) {
                v = true;
            }
        }
        return ui.set(sel, v);
    }

    /** InfoHud.tickWorld, every tick, on the world thread: should the coin row be up? (block = id of the block the player looks at) */
    static boolean coins(PlayerRef pr, Player player, String block) {
        try {
            if (pr == null || player == null) return true;
            PlayerTownJournalState s = state(pr);
            if (s == null || mode(pr.getUuid(), s.isHudShowGold()) != AUTO) return true;
            if (block != null && (block.contains("Quest_Board") || block.contains("Plot_Sign"))) return true;
            if (player.getHudManager().getCustomHud("AetherhavenShopSpot") != null) return true;
            CustomUIPage page = player.getPageManager().getCustomPage();
            if (page == null) return false;
            String name = page.getClass().getSimpleName();
            return name.contains("Shop") || name.contains("QuestBoard") || AUTO_PAGES.contains(name);
        } catch (Throwable t) {
            return true;
        }
    }

    /** InfoHud.update, every tick, on the world thread */
    static void tick(PlayerRef pr, Player player, InfoHud.St st) {
        try {
            if (pr == null || player == null || st == null) return;
            PlayerTownJournalState s = state(pr);
            if (s == null) return;
            int m = mode(pr.getUuid(), s.isHudShowGold());
            Integer old = SEEN.put(st, m);
            if (old != null && old == m) return;
            UICommandBuilder ui = new UICommandBuilder();
            ui.set("#GoldRow.Visible", InfoHud.rowVisible(st));
            ui.set("#GoldRightContent.Visible", m == ON || st.reveal >= 1);
            ui.setObject("#StatusPanel.Anchor", InfoHud.anchor(st, true));
            if (st.qTop != null) ui.setObject("#QuestPanel.Anchor", InfoHud.anchor(st, false));
            if (st.placeOn) InfoHud.placeAnchor(ui, st);
            InfoHud.send(pr, player, ui);
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- the journal

    /** JournalStyle.foot (whole journal built): the three words answer clicks */
    static void bind(UIEventBuilder ev) {
        try {
            for (int i = 0; i < IDS.length; i++)
                ev.addEventBinding(CustomUIEventBindingType.Activating, ROW + IDS[i], new EventData().append("Action", ACTIONS[i]), false);
        } catch (Throwable ignored) {
        }
    }

    /** JournalStyle.onOutbound, every journal packet: light the right word when the page sets the gold box */
    static void words(PlayerRef pr, CustomPage page, UICommandBuilder ui) {
        try {
            if (pr == null || page == null || page.commands == null) return;
            Boolean val = null;
            boolean whole = false;
            for (CustomUICommand c : page.commands) {
                if (c == null) continue;
                if (c.type == CustomUICommandType.Set && c.selector != null && c.selector.endsWith(CHECK) && c.data != null)
                    val = c.data.contains("true");
                else if (c.type == CustomUICommandType.Append && c.text != null && c.text.trim().equals("Aetherhaven/QuestJournal_Walk.ui"))
                    whole = true;
            }
            if (val == null && whole) {
                PlayerTownJournalState s = state(pr);
                if (s != null) val = s.isHudShowGold();
            }
            if (val == null) return;
            paint(ui, mode(pr.getUuid(), val));
        } catch (Throwable ignored) {
        }
    }

    static void paint(UICommandBuilder ui, int m) {
        for (int i = 0; i < IDS.length; i++) {
            boolean on = i + 1 == m;
            ui.set(ROW + IDS[i] + " #GW.Style.TextColor", on ? WORD_ON : WORD_OFF);
            ui.set(ROW + IDS[i] + " #GU.Visible", on);
        }
    }

    /** JournalStyle.onInbound, first: true = ours, handled */
    static boolean inbound(PlayerRef pr, Packet p) {
        try {
            if (pr == null || !(p instanceof CustomPageEvent e) || e.type != CustomPageEventType.Data || e.data == null) return false;
            String d = e.data;
            if (d.contains("PersonalSettingsReset")) {
                // Aetherhaven's reset turns gold back on: that is On
                auto(pr.getUuid(), false);
                return false;
            }
            int m = d.contains("\"AFGoldAuto\"") ? AUTO : d.contains("\"AFGoldOn\"") ? ON : d.contains("\"AFGoldOff\"") ? OFF : 0;
            if (m == 0) return false;
            Ref<EntityStore> ref = pr.getReference();
            if (ref == null || !ref.isValid()) return true;
            Store<EntityStore> store = ref.getStore();
            store.getExternalData().getWorld().execute(() -> apply(pr, ref, store, m));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void apply(PlayerRef pr, Ref<EntityStore> ref, Store<EntityStore> store, int m) {
        try {
            if (!ref.isValid()) return;
            PlayerTownJournalState s = store.getComponent(ref, PlayerTownJournalState.getComponentType());
            boolean gold = m != OFF;
            if (s != null && s.isHudShowGold() != gold) {
                s.setHudPreferences(s.isHudShowTime(), s.isHudShowDate(), gold, s.isHudShowQuests(),
                        s.getHudStatusPlacement(), s.getHudStatusX(), s.getHudStatusY(),
                        s.getHudQuestPlacement(), s.getHudQuestX(), s.getHudQuestY());
                store.putComponent(ref, PlayerTownJournalState.getComponentType(), s);
            }
            auto(pr.getUuid(), m == AUTO);
            Player player = store.getComponent(ref, Player.getComponentType());
            if (player == null) return;
            CustomUIPage page = player.getPageManager().getCustomPage();
            if (page == null || !page.getClass().getName().endsWith(".QuestJournalPage")) return;
            UICommandBuilder ui = new UICommandBuilder();
            ui.set(CHECK, gold);
            paint(ui, m);
            player.getPageManager().updateLegacyCustomPage(new CustomPage(page.getClass().getName(), false, false,
                    page.getLifetime(), ui.getCommands(), UIEventBuilder.EMPTY_EVENT_BINDING_ARRAY));
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- the saved choice

    static int mode(UUID id, boolean aetherhavenGold) {
        if (!aetherhavenGold) return OFF;
        load();
        return id != null && AUTO_PLAYERS.contains(id) ? AUTO : ON;
    }

    private static void auto(UUID id, boolean auto) {
        if (id == null) return;
        load();
        boolean changed = auto ? AUTO_PLAYERS.add(id) : AUTO_PLAYERS.remove(id);
        if (changed) save();
    }

    private static PlayerTownJournalState state(PlayerRef pr) {
        try {
            Ref<EntityStore> ref = pr.getReference();
            if (ref == null || !ref.isValid()) return null;
            return ref.getStore().getComponent(ref, PlayerTownJournalState.getComponentType());
        } catch (Throwable t) {
            return null;
        }
    }

    private static synchronized void load() {
        if (loaded) return;
        try {
            Field f = Class.forName("com.hexvane.aetherhaven.diamondui.Config", false, GoldMode.class.getClassLoader()).getDeclaredField("file");
            f.setAccessible(true);
            Path cfg = (Path) f.get(null);
            if (cfg == null) return; // Diamond UI not started yet: try again later
            loaded = true;
            file = cfg.resolveSibling("hud-gold.properties");
            if (!Files.isRegularFile(file)) return;
            Properties p = new Properties();
            try (InputStream in = Files.newInputStream(file)) {
                p.load(in);
            }
            for (String k : p.stringPropertyNames()) {
                if (!"auto".equalsIgnoreCase(p.getProperty(k, "").trim())) continue;
                try {
                    AUTO_PLAYERS.add(UUID.fromString(k.trim()));
                } catch (IllegalArgumentException ignored) {
                }
            }
        } catch (Throwable t) {
            loaded = true;
        }
    }

    private static synchronized void save() {
        Path f = file;
        if (f == null) return;
        try {
            Properties p = new Properties();
            for (UUID id : AUTO_PLAYERS) p.setProperty(id.toString(), "auto");
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            try (OutputStream out = Files.newOutputStream(tmp)) {
                p.store(out, "Diamond UI: players who set 'Show total gold' to Auto (On and Off live in Aetherhaven's own save)");
            }
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        } catch (Throwable ignored) {
        }
    }
}
