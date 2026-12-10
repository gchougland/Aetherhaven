package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.ui.PlayerTownJournalState;
import com.hexvane.aetherhaven.ui.ShowsTownGold;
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

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * "Show total gold" in the journal settings: Auto / On / Off, all kept in the player's {@link PlayerTownJournalState}.
 *  On   = HudShowGold on, HudGoldAuto off: the coin row always shows. The default.
 *  Auto = HudShowGold on, HudGoldAuto on: the coin row only comes up while the player looks at a quest board or plot
 *         sign, holds the shop spot tool, or has a {@link ShowsTownGold} screen open, then fades (InfoHud.tickWorld -> coins).
 *  Off  = HudShowGold off.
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
            if (s == null || mode(s) != AUTO) return true;
            if (block != null && (block.contains("Quest_Board") || block.contains("Plot_Sign"))) return true;
            if (player.getHudManager().getCustomHud("AetherhavenShopSpot") != null) return true;
            CustomUIPage page = player.getPageManager().getCustomPage();
            return page instanceof ShowsTownGold;
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** InfoHud.update, every tick, on the world thread */
    static void tick(PlayerRef pr, Player player, InfoHud.St st) {
        try {
            if (pr == null || player == null || st == null) return;
            PlayerTownJournalState s = state(pr);
            if (s == null) return;
            int m = mode(s);
            Integer old = SEEN.put(st, m);
            if (old != null && old == m) return;
            UICommandBuilder ui = new UICommandBuilder();
            ui.set("#GoldRow.Visible", InfoHud.rowVisible(st));
            ui.set("#GoldRightContent.Visible", m == ON || st.reveal >= 1);
            ui.setObject("#StatusPanel.Anchor", InfoHud.anchor(st, true));
            if (st.qTop != null) ui.setObject("#QuestPanel.Anchor", InfoHud.anchor(st, false));
            if (st.placeOn) InfoHud.placeAnchor(ui, st);
            InfoHud.send(pr, player, ui);
        } catch (RuntimeException ignored) {
        }
    }

    // ---------------------------------------------------------------- the journal

    /** JournalStyle.foot (whole journal built): the three words answer clicks */
    static void bind(UIEventBuilder ev) {
        for (int i = 0; i < IDS.length; i++)
            ev.addEventBinding(CustomUIEventBindingType.Activating, ROW + IDS[i], new EventData().append("Action", ACTIONS[i]), false);
    }

    /** JournalStyle.onOutbound, every journal packet: light the right word when the page sets the gold box */
    static void words(PlayerRef pr, CustomPage page, UICommandBuilder ui) {
        try {
            if (pr == null || page == null || page.commands == null) return;
            Boolean gold = null;     // the page's own gold box, when this packet sets it
            boolean whole = false;
            for (CustomUICommand c : page.commands) {
                if (c == null) continue;
                if (c.type == CustomUICommandType.Set && c.selector != null && c.selector.endsWith(CHECK) && c.data != null)
                    gold = c.data.contains("true");
                else if (c.type == CustomUICommandType.Append && c.text != null && c.text.trim().equals("Aetherhaven/QuestJournal_Walk.ui"))
                    whole = true;
            }
            if (gold == null && !whole) return;
            PlayerTownJournalState s = state(pr);
            if (s == null) return;
            boolean on = gold != null ? gold : s.isHudShowGold();
            paint(ui, !on ? OFF : s.isHudGoldAuto() ? AUTO : ON);
        } catch (RuntimeException ignored) {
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
        if (pr == null || !(p instanceof CustomPageEvent e) || e.type != CustomPageEventType.Data || e.data == null) return false;
        String d = e.data;
        int m = d.contains("\"AFGoldAuto\"") ? AUTO : d.contains("\"AFGoldOn\"") ? ON : d.contains("\"AFGoldOff\"") ? OFF : 0;
        if (m == 0) return false;
        Ref<EntityStore> ref = pr.getReference();
        if (ref == null || !ref.isValid()) return true;
        Store<EntityStore> store = ref.getStore();
        store.getExternalData().getWorld().execute(() -> apply(ref, store, m));
        return true;
    }

    private static void apply(Ref<EntityStore> ref, Store<EntityStore> store, int m) {
        if (!ref.isValid()) return;
        PlayerTownJournalState s = store.getComponent(ref, PlayerTownJournalState.getComponentType());
        if (s == null) return;
        boolean gold = m != OFF;
        s.setHudPreferences(s.isHudShowTime(), s.isHudShowDate(), gold, s.isHudShowQuests(),
                s.getHudStatusPlacement(), s.getHudStatusX(), s.getHudStatusY(),
                s.getHudQuestPlacement(), s.getHudQuestX(), s.getHudQuestY());
        s.setHudGoldAuto(m == AUTO);
        store.putComponent(ref, PlayerTownJournalState.getComponentType(), s);
        Player player = store.getComponent(ref, Player.getComponentType());
        if (player == null) return;
        CustomUIPage page = player.getPageManager().getCustomPage();
        if (page == null || !page.getClass().getName().endsWith(".QuestJournalPage")) return;
        UICommandBuilder ui = new UICommandBuilder();
        ui.set(CHECK, gold);
        paint(ui, m);
        player.getPageManager().updateLegacyCustomPage(new CustomPage(page.getClass().getName(), false, false,
                page.getLifetime(), ui.getCommands(), UIEventBuilder.EMPTY_EVENT_BINDING_ARRAY));
    }

    // ---------------------------------------------------------------- the saved choice

    static int mode(PlayerTownJournalState s) {
        if (!s.isHudShowGold()) return OFF;
        return s.isHudGoldAuto() ? AUTO : ON;
    }

    private static PlayerTownJournalState state(PlayerRef pr) {
        Ref<EntityStore> ref = pr.getReference();
        if (ref == null || !ref.isValid()) return null;
        return ref.getStore().getComponent(ref, PlayerTownJournalState.getComponentType());
    }
}
