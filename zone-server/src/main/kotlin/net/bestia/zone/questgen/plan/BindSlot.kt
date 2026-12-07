package net.bestia.zone.questgen.plan

/** The kinds of real thing a step can point at. Each is found by [QuestWorld]. */
enum class BindSlot {
  /** A townsperson who tells the true legend of the seed's subject. */
  LEGEND_TELLER,

  /** A townsperson whose house remembers how the seed's subject was lost. */
  LOSS_WITNESS,

  /** The named grave of a figure who once held the seed's subject. */
  KEEPER_GRAVE,

  /** The treasure cache the seed's subject lies in. */
  RELIC_CACHE,

  /** The standing town whose temple first kept the seed's subject. */
  HOME_TEMPLE,

  /** The town of the seed and the goods it lacks. */
  TOWN_NEED,

  /** A townsperson who tells the news of the seed, in a town that heard it. */
  NEWS_TELLER,

  /** A townsperson in the town of the seed, which has not heard the news. */
  NEWS_LISTENER,

  /** The head of the family that lost the seed's fallen soldier, and the heirloom it wants back. */
  FAMILY_HEAD,

  /** Where the seed's fallen soldier lies. */
  FALLEN_REMAINS,

  /** A townsperson who tells how the seed's world boss was bound. */
  SEAL_TELLER,

  /** The named grave of whoever sealed or slew the seed's world boss. */
  HERO_GRAVE,

  /** The cracking seal of the seed's world boss. */
  CRACKING_SEAL,

  /** A townsperson who tells where the seed's world boss is. */
  BOSS_TELLER,

  /** The seed's world boss itself, where it stands. */
  WORLD_BOSS,

  /** The fallen idol of the seed's ruin, and the stone that raising it takes. */
  IDOL_STONE,

  /** The fallen idol of the seed's ruin, and the good of its god that raising it takes. */
  IDOL_GOODS,

  /** A house of the avenger's town that tells of the seed's oath. */
  OATH_TELLER,

  /** The named grave of the one the seed's oath was sworn for. */
  SLAIN_GRAVE,

  /** The shade of who slew them, on the field they fell on. */
  SLAYER_SHADE,

  /** That grave again, and what a master lays on it to let the oath go. */
  SLAIN_OFFERING,

  /** The named grave of who slew them, and what a master lays on it. */
  SLAYER_OFFERING,
}
