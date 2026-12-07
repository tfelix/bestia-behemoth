package net.bestia.zone.pantheon

/**
 * What an offering laid before a god is, as far as the god cares. Only what stacks can be offered, so no gear.
 *
 * @param templeGood the `items.yml` identifier of the good a temple of a god who favours this kind keeps in stock
 */
enum class OfferingKind(val templeGood: String) {
  FOOD("bread"),
  AMMO("arrow"),
  MATERIAL("plank"),
  REMEDY("small_health_potion"),
}
