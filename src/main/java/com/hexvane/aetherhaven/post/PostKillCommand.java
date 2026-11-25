package com.hexvane.aetherhaven.post;

import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.museum.MuseumStacks;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;

/**
 * {@code /ah test postkill <step> [to]}: the hard-kill proofs of design B.5, for test servers only. It is refused unless
 * the server process was started with the environment variable {@code AETHERHAVEN_POSTKILL=1}, and it needs
 * {@code hytale:WorldEditor}.
 *
 * <ul>
 *   <li>{@code prep}: puts 7 iron bars and 25 gold in the caller's bag and writes their file.</li>
 *   <li>{@code send2} .. {@code send5} {@code <to>}: sends those to {@code <to>} through the Mailbox page's own code and
 *       halts the process ({@code Runtime.halt}) right after that step; {@code sendall} sends without halting.</li>
 *   <li>{@code claim2} .. {@code claim5}: takes the caller's first parcel and halts after that step; {@code claimall}
 *       takes it without halting.</li>
 *   <li>{@code count}: once the ledger has settled the caller's join, prints the copies: iron and gold in the caller's
 *       bag and in the ledger.</li>
 * </ul>
 * Results go to the server log as lines starting {@code POSTKILL}.
 */
final class PostKillCommand extends AbstractPlayerCommand {
    static final String GUARD = "AETHERHAVEN_POSTKILL";
    static final String IRON = "Ingredient_Bar_Iron";
    private final RequiredArg<String> stepArg = withRequiredArg("step", "prep, send2..send5, sendall, claim2..claim5, claimall or count", ArgTypes.STRING);
    private final OptionalArg<String> toArg = withOptionalArg("to", "recipient name for a send", ArgTypes.STRING);

    PostKillCommand() {
        super("postkill", "Test servers only: send or claim post and stop the server hard after one step");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected void execute(
        @Nonnull CommandContext context, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
        @Nonnull PlayerRef playerRef, @Nonnull World world
    ) {
        if (!"1".equals(System.getenv(GUARD))) {
            context.sendMessage(Message.raw("postkill is for test servers only (start the server with " + GUARD + "=1)."));
            return;
        }
        String step = stepArg.get(context).trim().toLowerCase(Locale.ROOT);
        UUID me = playerRef.getUuid();
        CombinedItemContainer bag = PostHands.bag(store, ref);
        PostService post = PostService.live();
        if (me == null || bag == null || post == null) {
            say("error post or player not ready");
            return;
        }
        if (step.equals("prep")) {
            bag.addItemStacks(List.of(new ItemStack(IRON, 7), new ItemStack(GoldCoinPayment.coinItemId(), 25)));
            PlayerFileCommit.writeNow(ref).thenAccept(ok -> say("prep written=" + ok));
            return;
        }
        if (step.equals("count")) {
            CompletableFuture.allOf(post.ledger().flush(), post.store().flush()).thenRun(() -> world.execute(() -> count(store, ref, playerRef, post)));
            return;
        }
        if (step.startsWith("send")) {
            arm(step.equals("sendall") ? null : step);
            List<PostHands.Pick> picks = new ArrayList<>();
            for (short i = 0; i < bag.getCapacity(); i++) {
                ItemStack s = bag.getItemStack(i);
                if (s != null && !s.isEmpty() && IRON.equals(s.getItemId())) {
                    picks.add(new PostHands.Pick(i, s.getQuantity(), MuseumStacks.encode(s)));
                    break;
                }
            }
            String to = toArg.provided(context) ? toArg.get(context) : "";
            PostDesk.send(ref, store, playerRef, new PostDesk.Form(to, "Kill proof", "Iron and gold.", picks, 25))
                .thenAccept(r -> say("send done refusal=" + r.refusal() + " outcome=" + r.outcome()));
            return;
        }
        if (step.startsWith("claim")) {
            arm(step.equals("claimall") ? null : step);
            String letterId = null;
            for (PostStore.Letter l : post.inbox(me)) {
                if (PostStore.hasParcel(l, post.ledger())) {
                    letterId = l.id();
                    break;
                }
            }
            if (letterId == null) {
                say("claim nothing to take");
                return;
            }
            PostDesk.claim(ref, store, me, letterId)
                .thenAccept(r -> say("claim done refusal=" + r.refusal() + " outcome=" + r.outcome()));
            return;
        }
        if (step.equals("fill")) {
            // Fills empty bag slots with stone, leaving the given number free (default 1).
            int leave = 1;
            try {
                leave = toArg.provided(context) ? Integer.parseInt(toArg.get(context).trim()) : 1;
            } catch (NumberFormatException ignored) {
                // Keep one free.
            }
            List<Short> empty = new ArrayList<>();
            for (short i = 0; i < bag.getCapacity(); i++) {
                ItemStack s = bag.getItemStack(i);
                if (s == null || s.isEmpty()) {
                    empty.add(i);
                }
            }
            for (int i = 0; i < empty.size() - leave; i++) {
                bag.setItemStackForSlot(empty.get(i), new ItemStack("Rock_Stone", 1));
            }
            say("fill free=" + Math.min(leave, empty.size()));
            return;
        }
        if (step.equals("openmailbox")) {
            int[] p = testMailbox;
            com.hypixel.hytale.server.core.entity.entities.Player player =
                store.getComponent(ref, com.hypixel.hytale.server.core.entity.entities.Player.getComponentType());
            if (p == null || player == null) {
                say("openmailbox none");
                return;
            }
            player.getPageManager().openCustomPage(ref, store, new com.hexvane.aetherhaven.mail.MailboxPage(playerRef, null,
                new com.hypixel.hytale.protocol.BlockPosition(p[0], p[1] + 1, p[2])));
            say("openmailbox opened");
            return;
        }
        if (step.equals("mailbox") || step.equals("mailboxcheck")) {
            mailbox(step, store, ref, world, toArg.provided(context) ? toArg.get(context) : null);
            return;
        }
        context.sendMessage(Message.raw("Unknown step " + step));
        // Also in the log, so a test driver waiting for a word can be released by the player.
        say("unknown step " + step);
    }

    /** Halts the process right after the named step; null disarms. */
    private static void arm(String step) {
        if (step == null) {
            PostService.killHook = null;
            return;
        }
        if (!PostService.KILL_STEPS.contains(step)) {
            say("error unknown step " + step);
            return;
        }
        PostService.killHook = s -> {
            if (s.equals(step)) {
                say("halting after " + s);
                Runtime.getRuntime().halt(137);
            }
        };
    }

    private static void count(Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, PostService post) {
        CombinedItemContainer bag = PostHands.bag(store, ref);
        int bagIron = bag == null ? -1 : InventoryMaterials.count(bag, IRON);
        int bagGold = bag == null ? -1 : InventoryMaterials.count(bag, GoldCoinPayment.coinItemId());
        int ledgerIron = 0;
        int ledgerGold = 0;
        List<String> states = new ArrayList<>();
        for (Custody.Entry e : post.ledger().all()) {
            states.add(e.state().name());
            if (e.holdsGoods()) {
                ledgerGold += e.gold();
                for (String s : e.stacks()) {
                    ItemStack stack = MuseumStacks.decode(s);
                    if (stack != null && IRON.equals(stack.getItemId())) {
                        ledgerIron += stack.getQuantity();
                    }
                }
            }
        }
        PlayerPostState state = PlayerPostState.getOrNull(store, ref);
        say("count player=" + player.getUsername() + " bagIron=" + bagIron + " bagGold=" + bagGold + " ledgerIron=" + ledgerIron
            + " ledgerGold=" + ledgerGold + " entries=" + states + " letters=" + post.inbox(player.getUuid()).size()
            + " outbox=" + (state == null ? 0 : state.outbox().size()) + " received=" + (state == null ? 0 : state.received().size()));
    }

    /** Where {@code mailbox} put the test mailbox (memory only). */
    private static volatile int[] testMailbox;

    /**
     * {@code mailbox [--to=owner]}: places a Mailbox two blocks east of the caller, owned by the named player (or the
     * caller). {@code mailboxcheck}: prints the block there and its owner, after the flag switcher has had its turn.
     */
    private static void mailbox(String step, Store<EntityStore> store, Ref<EntityStore> ref, World world, String ownerName) {
        if (step.equals("mailbox")) {
            com.hypixel.hytale.math.vector.Transform t = store.getComponent(ref, com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType()).getTransform();
            int x = (int) Math.floor(t.getPosition().x) + 2;
            int y = (int) Math.floor(t.getPosition().y);
            int z = (int) Math.floor(t.getPosition().z);
            UUID owner = store.getComponent(ref, com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType()).getUuid();
            PlayerDirectory dir = PostBootstrap.directory();
            if ("none".equalsIgnoreCase(ownerName)) {
                owner = null;
            } else if (ownerName != null && dir != null && dir.find(ownerName) != null) {
                owner = dir.find(ownerName).best().uuid();
            }
            boolean placed = com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.setBlockByKey(world, x, y, z, MailboxOwner.MAILBOX_ID, 0);
            boolean owned = MailboxOwner.set(world, x, y, z, owner);
            testMailbox = new int[] {x, y, z};
            say("mailbox placed=" + placed + " owned=" + owned + " at " + x + " " + y + " " + z + " owner=" + owner);
            return;
        }
        int[] p = testMailbox;
        if (p == null) {
            say("mailboxcheck none");
            return;
        }
        com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType bt =
            com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.blockType(world, p[0], p[1], p[2]);
        MailboxOwner o = MailboxOwner.at(world, p[0], p[1], p[2]);
        say("mailboxcheck block=" + (bt == null ? null : bt.getId()) + " owner=" + (o == null ? "no component" : o.owner()));
    }

    private static void say(String line) {
        System.out.println("POSTKILL " + line);
        System.out.flush();
    }
}
