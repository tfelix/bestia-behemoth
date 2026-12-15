package net.bestia.zone.honor

/** Everything that changes a Master's honor. What each one is worth lives in `honor.yml`. */
enum class HonorAct {
  KILL_NPC,
  KILL_PLAYER,

  /** An opposing-Order player at least 10 levels below the killer; an even fight between Orders is free. */
  KILL_WEAK_OPPOSING_PLAYER,
  KILL_PLAYER_BESTIA,
  STEAL_MUNDANE,
  STEAL_SUPERIOR,
  STEAL_RARE,
  STEAL_LEGENDARY,
  DAMAGE_BUILDING,
  DISPEL_WARD_STONE,
  DESTROY_WARD_STONE,
  ABANDON_COMMISSION,
  /** A master whose global honor is below zero. Never earns more than the victim's honor is below zero. */
  KILL_OUTLAW,

  /** A master who carries the THIEF mark. */
  KILL_THIEF,
  DEFEND_FROM_AGGRESSOR,
  HELP_NPC,
  COMPLETE_COMMISSION,
  RETURN_STOLEN_ITEM,

  /** Helping end a world event that threatened a settlement: an apex nearby, a rift drained or sealed. */
  DEFEND_SETTLEMENT,

  /** Coin given to a town work, once per `economy.town-works.coins-per-honor`. */
  DONATE_TO_TOWN,

  /** Killing the species a nearby town holds sacred, see [net.bestia.zone.pantheon.SacredKillReporter]. */
  KILL_SACRED_BESTIA,

  /** Keeping a town god's custom: an offering at dusk, the bell on the town's day of mourning. */
  KEEP_CUSTOM,

  /** Breaking one in front of the town: working a craft station on its god's day. */
  BREAK_CUSTOM,

  /** One of the three greatest offerings at a town god's feast. */
  WIN_FEAST_CONTEST,

  /** Buying from the hidden faithful of a cult the town's people hunted. */
  TRADE_WITH_CULT,
}
