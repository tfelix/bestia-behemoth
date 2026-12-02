package net.bestia.zone.battle.damage

import net.bestia.zone.battle.BestiaKind
import net.bestia.zone.battle.Element
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Nature
import net.bestia.zone.battle.mark.HuntersMarks
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId

/**
 * Weighs a hit by both sides' [DamageModifiers] at the moment it is staged on its target. Every path that hurts
 * something - a swing, a skill, a patch of fire - goes through here, so the number the client shows is the number
 * that lands.
 */
object DamageLanding {

  /** What [weigh] reads, for the systems that call it. */
  val READS: ComponentClassSet =
    setOf(CombatStats::class, Nature::class, Master::class, OwnedBestia::class, Position::class) + HuntersMarks.READS

  /** How near its master a bestia has to fight for Pack Bond. */
  private const val PACK_BOND_TILES = 15

  fun weigh(world: World, attackerId: EntityId?, targetId: EntityId, kind: HitKind, amount: Int): Int {
    if (kind.form == HitForm.OTHER) {
      return amount
    }
    val defender = sideOf(world, targetId) ?: return amount

    val packHunt = attackerId?.let { packHuntPercent(world, it, targetId) + packBondPercent(world, it) } ?: 0

    return DamageModifiers.weigh(amount, kind, attackerId?.let { sideOf(world, it) }, defender, packHunt)
  }

  /** A bestia's Pack Hunt bonus against [targetId], when its master marked it. */
  private fun packHuntPercent(world: World, attackerId: EntityId, targetId: EntityId): Int {
    val percent = world.get(attackerId, CombatStats::class)?.values?.markedPreyDamagePercent ?: 0
    if (percent == 0) return 0

    val masterId = world.get(attackerId, OwnedBestia::class)?.masterId ?: return 0
    return if (HuntersMarks.isMarkedByMaster(world, targetId, masterId)) percent else 0
  }

  /**
   * A bestia whose master wears Pack Bond and stands within [PACK_BOND_TILES] of it. Only an owned bestia's blow
   * looks for its master, among the few masters in the world.
   */
  private fun packBondPercent(world: World, attackerId: EntityId): Int {
    val masterId = world.get(attackerId, OwnedBestia::class)?.masterId ?: return 0
    val at = world.get(attackerId, Position::class)?.toVec3L() ?: return 0
    var percent = 0
    world.query(Master::class, CombatStats::class, Position::class).each { id ->
      if (get<Master>().masterId != masterId) return@each
      val bond = get<CombatStats>().values.packBondPercent
      if (bond > 0 && get<Position>().toVec3L().distance(at) <= PACK_BOND_TILES) percent = bond
    }

    return percent
  }

  private fun sideOf(world: World, entityId: EntityId): DamageModifiers.Side? {
    val combat = world.get(entityId, CombatStats::class)?.values ?: return null
    val nature = world.get(entityId, Nature::class)

    return DamageModifiers.Side(
      modifiers = combat.damageModifiers,
      kind = nature?.kind ?: masterKindOf(world, entityId),
      element = combat.elementOverride ?: nature?.element ?: Element.NORMAL,
      boss = nature?.boss == true,
    )
  }

  /** A master has no species. RO counts a player as a demi-human, which is our humanoid. */
  private fun masterKindOf(world: World, entityId: EntityId): BestiaKind? {
    return if (world.has(entityId, Master::class)) BestiaKind.HUMANOID else null
  }
}
