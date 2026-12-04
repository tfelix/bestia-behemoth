package net.bestia.zone.battle.ammo

/**
 * The kind of ammunition a ranged weapon fires and an ammo item is. A weapon shoots only ammo of its own kind,
 * so a crossbow later skips the arrows in a shared quiver.
 */
enum class AmmoType {
  ARROW,
  BOLT,
  STONE,

  /** Hooked on a fishing line, never shot: see `fishing.yml`. */
  BAIT,

  /**
   * Thrown by hand: no weapon fires it, an empty right hand does. A thrown item carries its own `attack-range`.
   * See [net.bestia.zone.item.equip.EquipmentStatusContributor].
   */
  THROWN,
}
