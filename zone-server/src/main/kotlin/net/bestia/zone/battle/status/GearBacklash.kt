package net.bestia.zone.battle.status

/**
 * The price of a cursed piece of gear: each weapon blow its wearer lands has a [chancePermille] chance to [bite] the
 * wearer back. Rolled by `GearBacklashSystem`.
 */
data class GearBacklash(val chancePermille: Int, val bite: Bite) {

  sealed interface Bite {

    /** Lands on the wearer for [seconds], past the gate and blanket immunity: a price paid, not an attack. */
    data class Status(val effect: StatusEffectId, val seconds: Double) : Bite

    data class ManaLoss(val percentOfCurrent: Int) : Bite

    data class WeaponWear(val points: Int) : Bite
  }
}
