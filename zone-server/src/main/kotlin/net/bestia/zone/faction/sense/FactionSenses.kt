package net.bestia.zone.faction.sense

import net.bestia.zone.casting.OrderSenses
import net.bestia.zone.casting.sense.SenseKind
import net.bestia.zone.casting.sense.SenseMark
import net.bestia.zone.casting.sense.SenseMarksSMSG
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.mana.ManaConcentrationService
import net.bestia.zone.world.mana.ManaTier
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.rift.Rifts
import net.bestia.zone.worldevent.rift.SealStones
import org.springframework.stereotype.Component
import kotlin.math.hypot
import kotlin.math.roundToLong

/** Measure, Scent the Wound and Rally. Positions are voxels, the map counts metres, rifts already do. */
@Component
class FactionSenses(
  private val mana: ManaConcentrationService,
  private val provinces: ProvinceService,
  private val sealStones: SealStones,
  private val rifts: Rifts,
  private val rallies: FactionRallies,
  private val worldService: WorldService,
  private val messages: OutMessageProcessor,
) : OrderSenses {

  /** Everybody else only learns the tier: the exact density is the Circle's craft. So is finding a rift seed near. */
  override fun measure(world: World, caster: EntityId) {
    val accountId = world.get(caster, Account::class)?.accountId ?: return
    val at = world.get(caster, Position::class)?.toVec3L() ?: return
    val voxel = worldService.config.voxelSize
    val x = at.x * voxel
    val y = at.y * voxel

    val density = mana.densityAt(at)
    val mark = SenseMark(
      SenseKind.MANA_MEASURE, x, y, label = ManaTier.of(density).name, refId = (density * PERCENT).roundToLong(),
    )
    val seeds = rifts.active()
      .filter { it.phase == StoredRift.Phase.KNOT && hypot(it.x - x, it.y - y) <= SEED_NOTICE_METRES }
      .map { SenseMark(SenseKind.RIFT_KNOT, it.x, it.y) }
    messages.sendToPlayer(accountId, SenseMarksSMSG(listOf(mark) + seeds, MEASURE_SECONDS))
  }

  override fun scentWounds(world: World, caster: EntityId) {
    val accountId = world.get(caster, Account::class)?.accountId ?: return
    val at = world.get(caster, Position::class)?.toVec3L() ?: return
    val voxel = worldService.config.voxelSize
    val province = provinces.provinceAt(at.x * voxel, at.y * voxel)?.index

    val stones = sealStones.all()
      .map { SenseMark(SenseKind.SEAL_STONE, it.x * voxel, it.y * voxel) }
      .filter { provinces.provinceAt(it.eastMetres, it.northMetres)?.index == province }
    val knots = rifts.active()
      .filter { it.phase == StoredRift.Phase.KNOT && it.provinceIndex == province }
      .map { SenseMark(SenseKind.RIFT_KNOT, it.x, it.y) }

    messages.sendToPlayer(accountId, SenseMarksSMSG(if (province == null) emptyList() else stones + knots, SCENT_SECONDS))
  }

  override fun rally(world: World, caster: EntityId) {
    val faction = world.get(caster, FactionMembership::class)?.faction ?: return
    val at = world.get(caster, Position::class)?.toVec3L() ?: return
    val name = world.get(caster, Master::class)?.name.orEmpty()
    val voxel = worldService.config.voxelSize

    rallies.call(faction, at.x * voxel, at.y * voxel, name)
  }

  private companion object {
    const val PERCENT = 100.0
    const val MEASURE_SECONDS = 30
    const val SCENT_SECONDS = 120

    /** How near a rift seed must lie for Measure to find it, in metres. */
    const val SEED_NOTICE_METRES = 300.0
  }
}
