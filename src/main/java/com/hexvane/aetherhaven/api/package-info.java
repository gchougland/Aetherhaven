/**
 * Aetherhaven's public extension points for addon mods. Declare {@code "Hexvane:Aetherhaven"} as a dependency in your
 * manifest and compile against the Aetherhaven jar ({@code compileOnly}); your plugin then runs in its own
 * classloader and calls these types directly.
 *
 * <p>Every hook is inert without an addon: with nothing registered, Aetherhaven behaves, saves and draws exactly as
 * it does without this package. Every registry is thread-safe, returns an {@link com.hexvane.aetherhaven.api.AddonRegistration}
 * to undo the registration, and survives a provider that throws (logged once, then treated as "no").
 *
 * <ul>
 *   <li>H1 {@link com.hexvane.aetherhaven.api.NpcInteractionOverrides}: replace a villager's prompt and interaction.</li>
 *   <li>H5 {@code CuriosityEvents.onRegistration}, and the events {@code town.created}, {@code town.dissolved},
 *       {@code quest.completed} in {@link com.hexvane.aetherhaven.plugin.CuriosityEvents}.</li>
 *   <li>H6 {@code TownRecord.getAddonData(namespace)} and {@code peekAddonData}: per-town JSON saved with the town.</li>
 *   <li>H7 {@link com.hexvane.aetherhaven.api.TownSettingRows}: a choice row in the town's settings.</li>
 *   <li>H10 {@link com.hexvane.aetherhaven.api.VillagerAttachmentContributors}: attachments on villagers.</li>
 *   <li>H11 {@link com.hexvane.aetherhaven.api.VillagerActivity}: what a villager is doing, read only.</li>
 *   <li>H13 {@link com.hexvane.aetherhaven.api.AddonDialogue}: dialogue conditions and actions.</li>
 *   <li>A1 {@link com.hexvane.aetherhaven.api.CritterCatchService}: one critter net swing with every base rule.</li>
 *   <li>{@link com.hexvane.aetherhaven.api.AddonAssetPacks}: a second asset pack inside an addon's jar.</li>
 *   <li>{@link com.hexvane.aetherhaven.api.DialogueCondition}, {@link com.hexvane.aetherhaven.api.DialogueAction} and
 *       {@link com.hexvane.aetherhaven.api.DialogueOutcome}: H13 handlers that name no internal type.</li>
 *   <li>{@link com.hexvane.aetherhaven.api.AddonQuestObjectives}: quest steps counted by an addon.</li>
 *   <li>{@link com.hexvane.aetherhaven.api.VillagerBuyers}: a villager who buys from the player, on the base's page.</li>
 *   <li>{@link com.hexvane.aetherhaven.api.CalendarDates}: the base's calendar (season, day, year).</li>
 *   <li>{@link com.hexvane.aetherhaven.api.AddonLandmarks}: landmark types from code, per-landmark data, callbacks
 *       when a landmark is discovered, entered, cleared or claimed, and the landmark lookups.</li>
 * </ul>
 *
 * <p>General rules: never write the entity store from a listener, a provider or a condition; defer with
 * {@code world.execute}. Use your own namespace for every id, data key and translation key.
 */
package com.hexvane.aetherhaven.api;
