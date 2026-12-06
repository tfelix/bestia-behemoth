package net.bestia.zone.worldevent.rift

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.casting.RiftSeedRites
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.WorldObjectResidencyService
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.mana.ManaField
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.persistence.StoredRift.Phase
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component
import kotlin.math.hypot

/**
 * The rank-5 rites at a knot, which players call a rift seed: Chaos opens it at once, Eternity ends it in a seal
 * stone, the Circle stops its clock. A hold keeps the other two off unless their Potency beats it, as a Dispel has
 * to beat a Temper. The hold rides on the rift's Temper fields, which a knot never uses otherwise. On the tick.
 */
@Component
class RiftSeeds(
  private val rifts: Rifts,
  private val field: ManaField,
  private val config: RiftConfig,
  private val clock: BestiaClock,
  private val ground: RiftGround,
  private val sealStones: SealStones,
  private val residency: WorldObjectResidencyService,
  private val worldService: WorldService,
  private val events: ApplicationEventPublisher,
  private val out: OutMessageProcessor,
) : RiftSeedRites {

  override fun seedNear(world: World, caster: EntityId): Boolean {
    return nearestSeed(world, caster) != null
  }

  override fun quicken(world: World, caster: EntityId, potency: Int): Boolean {
    val seed = reachableSeed(world, caster, potency) ?: return false
    // Every rift's state moves under the field's lock, see RiftSystem. It opens at the rift system's next step.
    synchronized(field) { seed.opensAtSecond = clock.now().absoluteSecond }

    events.publishEvent(RiftSeedQuickenedEvent(seed.id, seed.provinceIndex, caster, positionOf(world, caster)))
    return true
  }

  override fun seal(world: World, caster: EntityId, potency: Int): Boolean {
    val seed = reachableSeed(world, caster, potency) ?: return false
    val at = ground.at(seed.x, seed.y) ?: positionOf(world, caster) ?: return false
    residency.placeNow(world, sealStones.raise(at, seed.reservoir, clock.now().absoluteSecond))

    synchronized(field) {
      seed.reservoir = 0.0
      seed.temperedUntilSecond = 0
      seed.phase = Phase.SEALED
    }
    rifts.saveAll(listOf(seed))

    events.publishEvent(RiftSeedSealedEvent(seed.id, seed.provinceIndex, caster, at))
    return true
  }

  override fun hold(world: World, caster: EntityId, potency: Int): Boolean {
    val seed = nearestSeed(world, caster)
    if (seed == null) {
      refuse(world, caster, OpError.FACTION_NO_RIFT_SEED)
      return false
    }

    val now = clock.now().absoluteSecond
    synchronized(field) {
      if (!seed.isTempered(now)) seed.nextTemperDeedSecond = now + bestiaSeconds(HOUR_SECONDS)
      seed.temperedUntilSecond = now + bestiaSeconds(config.seedHoldRealHours * HOUR_SECONDS)
      seed.temperPotency = potency
    }

    events.publishEvent(RiftSeedHeldEvent(seed.id, seed.provinceIndex, caster, positionOf(world, caster)))
    return true
  }

  /** Ends a hold that ran out, and tells every real hour it held. On the tick, in the rift system's deferred block. */
  fun tend(seed: StoredRift, now: Long) {
    if (seed.phase != Phase.KNOT || seed.temperedUntilSecond == 0L) return

    if (!seed.isTempered(now)) {
      seed.temperedUntilSecond = 0
      return
    }
    if (now >= seed.nextTemperDeedSecond) {
      seed.nextTemperDeedSecond += bestiaSeconds(HOUR_SECONDS)
      events.publishEvent(RiftSeedHoldHeldEvent(seed.id, seed.provinceIndex))
    }
  }

  /** The seed near [caster] that a rite of [potency] may act on: a hold it beats breaks, one it does not refuses it. */
  private fun reachableSeed(world: World, caster: EntityId, potency: Int): StoredRift? {
    val seed = nearestSeed(world, caster)
    if (seed == null) {
      refuse(world, caster, OpError.FACTION_NO_RIFT_SEED)
      return null
    }
    if (!seed.isTempered(clock.now().absoluteSecond)) return seed

    if (potency <= seed.temperPotency) {
      refuse(world, caster, OpError.FACTION_RIFT_SEED_HELD)
      return null
    }
    synchronized(field) { seed.temperedUntilSecond = 0 }
    return seed
  }

  private fun nearestSeed(world: World, caster: EntityId): StoredRift? {
    val at = positionOf(world, caster) ?: return null
    val voxel = worldService.config.voxelSize
    val x = at.x * voxel
    val y = at.y * voxel

    return rifts.active()
      .filter { it.phase == Phase.KNOT && hypot(it.x - x, it.y - y) <= config.seedReachMetres }
      .minByOrNull { hypot(it.x - x, it.y - y) }
  }

  private fun positionOf(world: World, entity: EntityId): Vec3L? {
    return world.get(entity, Position::class)?.toVec3L()
  }

  /** The cast is paid by now, so at least the caster learns why nothing happened. */
  private fun refuse(world: World, caster: EntityId, error: OpError) {
    world.get(caster, Account::class)?.let { out.sendToPlayer(it.accountId, OperationErrorSMSG(error)) }
  }

  private fun bestiaSeconds(realSeconds: Double): Long {
    return (realSeconds * clock.speedFactor).toLong()
  }

  private companion object {
    const val HOUR_SECONDS = 3600.0
  }
}
