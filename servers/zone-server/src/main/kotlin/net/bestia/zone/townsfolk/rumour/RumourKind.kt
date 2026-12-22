package net.bestia.zone.townsfolk.rumour

/**
 * A thing that happened in play recently enough that nobody has written it down.
 *
 * The chronicle covers everything up to the present year and nothing after it, so this enum is the
 * short list of things a town can be talking about that the seed cannot produce.
 *
 * **A kind belongs here only once something posts it.** A kind with no producer is a phrasing nobody
 * can ever reach, which is the same mistake as an event class no townsperson can mention - and the more
 * expensive half of it, because a translator is paid for the line either way.
 */
enum class RumourKind(
  /** 0 to 100, on `EventKind.baseImportance`'s scale, so a rumour and a chronicle memory compare. */
  val baseImportance: Int,
  /** How many days before nobody brings it up any more. */
  val lifetimeDays: Int,
  /** News about a date is told more the nearer it comes, instead of less and less. */
  val buildsUp: Boolean = false,
) {

  /** Something large killed close enough to the walls that people heard about it. */
  BOSS_SLAIN(baseImportance = 55, lifetimeDays = 20),

  /** A town nearby is gone: its last building fell, to water, fire, beasts or people. */
  TOWN_FELL(baseImportance = 75, lifetimeDays = 60),

  /** A town nearby will never forgive a Master for what they did there. Posted by `HonorGossipSystem`. */
  MISDEED_SEEN(baseImportance = 60, lifetimeDays = 30),

  /** Lights at night and strange plants nearby: the mana there turned Uneasy. Posted by `ManaRumourReporter`. */
  STRANGE_LIGHTS(baseImportance = 30, lifetimeDays = 10),

  /** The bestia nearby grow bigger and bolder: the mana there turned Ominous. */
  RESTLESS_BEASTS(baseImportance = 45, lifetimeDays = 15),

  /** Stones stand up out of the ground nearby and storms come: the mana there reached the Storms tier. */
  STONES_RISEN(baseImportance = 55, lifetimeDays = 20),

  /** A rift tore open nearby and things are coming out of it. Posted by `RiftSystem`. */
  RIFT_OPENED(baseImportance = 80, lifetimeDays = 15),

  /** A rift nearby was sealed; a stone stands where its gate was. */
  RIFT_SEALED(baseImportance = 70, lifetimeDays = 30),

  /** A rift nobody sealed collapsed and poured its mana over the land. */
  RIFT_COLLAPSED(baseImportance = 85, lifetimeDays = 40),

  /** Old talk of a rare bestia that lives near here and when it comes. Posted by `RareBestiaHints`. */
  RARE_BESTIA_HINT(baseImportance = 25, lifetimeDays = 8),

  /** Someone saw a rare bestia nearby, just now. */
  RARE_BESTIA_SEEN(baseImportance = 55, lifetimeDays = 2),

  /** An alpha grew from a pack nobody hunts and prowls the road: torn sheep, tracks, a traveller attacked. */
  ALPHA_PROWLS(baseImportance = 60, lifetimeDays = 6),

  /** An old seal nearby cracks and hums under the mana. */
  SEAL_CRACKING(baseImportance = 65, lifetimeDays = 3),

  /** A ritual made the cracking seal whole again. */
  SEAL_REINFORCED(baseImportance = 55, lifetimeDays = 15),

  /** Nobody came: the seal broke, and what it held is free. */
  SEAL_BROKEN(baseImportance = 90, lifetimeDays = 40),

  /** Brigands robbed travellers on the road, and their tracks lead into the hills. See `TownRaidEvent`. */
  ROAD_ROBBED(baseImportance = 55, lifetimeDays = 3),

  /** The brigands came down from the hills and march on the town. */
  RAIDERS_MARCH(baseImportance = 75, lifetimeDays = 2),

  /** The brigands and their chief were killed before they could take anything. */
  RAIDERS_ROUTED(baseImportance = 60, lifetimeDays = 15),

  /** Nobody stopped them: the brigands plundered the town and left. */
  TOWN_RAIDED(baseImportance = 80, lifetimeDays = 30),

  /** The doomsday reached a new stage. Told around where it began. */
  DOOM_GROWS(baseImportance = 90, lifetimeDays = 30),

  /** An Order laid a Cornerstone, or its temple came a phase further. Rivals hear it too. */
  TEMPLE_RISING(baseImportance = 60, lifetimeDays = 14),

  /** An Order's temple was razed by its rivals. */
  TEMPLE_RAZED(baseImportance = 75, lifetimeDays = 21),

  /** Somebody took an artifact out of a temple's treasury box, and nobody saw who. Posted by `reliquary`. */
  RELIC_STOLEN(baseImportance = 70, lifetimeDays = 30),

  /** Somebody took an artifact out of a temple's treasury box, and townsfolk saw who. */
  RELIC_STOLEN_SEEN(baseImportance = 75, lifetimeDays = 30),

  /** A wandering company will be in a town at a known hour. The rest are posted by `WandererNews` too. */
  WANDERER_COMING(baseImportance = 85, lifetimeDays = 6, buildsUp = true),

  /** Somebody odd was seen on the roads nearby. */
  WANDERER_GOSSIP(baseImportance = 50, lifetimeDays = 3),

  /** A wandering company stayed in this town. */
  WANDERER_WAS_HERE(baseImportance = 60, lifetimeDays = 12),

  /** A wandering company broke up after one of them was killed. */
  WANDERER_BROKE_UP(baseImportance = 75, lifetimeDays = 60),

  /** Somebody who travelled alone was killed. */
  WANDERER_DIED(baseImportance = 75, lifetimeDays = 60),

  /** A world boss has left its lair and marches on a town nearby. Posted by `WorldBossRumours`. */
  BOSS_MARCHES(baseImportance = 85, lifetimeDays = 2),

  /** A world boss wrecked houses in a town nearby and went home. */
  BOSS_RAIDED(baseImportance = 80, lifetimeDays = 20),

  /** Somebody drove a world boss off before it was done with a town nearby. */
  BOSS_DRIVEN_OFF(baseImportance = 80, lifetimeDays = 20),
}
