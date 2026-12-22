package net.bestia.zone.battle.ecs.status

import net.bestia.zone.battle.BestiaKind
import net.bestia.zone.battle.Element
import net.bestia.zone.battle.Size
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.Component

/**
 * What a creature is made of: the element every hit on it is weighed against, and its body size.
 *
 * Set once at spawn from the species and never changed, so it needs no dirty tracking. An entity without
 * one - a master, a prop - counts as [Element.NORMAL] and [Size.MEDIUM].
 *
 * [size] weighs the attacker's weapon type against this body, Ragnarok Online's size table: see `SizeModifier`.
 */
data class Nature(
  val element: Element,
  val size: Size,

  /** Scales the damage of its skills, as the Bestia Blueprint calculator fitted it for the species. */
  val attackPower: Float = 1f,

  /** Effects that never land on this species, whatever the roll. */
  val statusImmunities: Set<StatusEffectId> = emptySet(),

  /** What the species is, which a holy skill reads to find the undead. Null for a body of no species. */
  val kind: BestiaKind? = null,
  val boss: Boolean = false,

  /** Body weight in kilograms; a body slam lands harder from a heavier body. */
  val weight: Int = 0,

  /** Whether its death soaks the ground with blood. */
  val leavesBlood: Boolean = true,
) : Component
