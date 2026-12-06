package net.bestia.zone.worldevent.ward

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.casting.WardRites
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.loot.LootItemEntitySpawner
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.prop.WorldObjectResidencyService
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.mana.ManaField
import net.bestia.zone.worldevent.persistence.StoredWard
import net.bestia.zone.worldevent.rift.RiftConfig
import net.bestia.zone.worldevent.rift.Rifts
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component
import kotlin.math.hypot

/**
 * Raise a Ward: beside a full ward pillar it empties that one into Mana Crystals, anywhere else it raises the
 * caster's ward, taking its old one down. A ward keeps its distance from other wards and from every rift's pull, so
 * Eternity cannot drain a rift's land out from under it. On the tick.
 */
@Component
class WardPillars(
  private val wards: Wards,
  private val takedown: WardTakedown,
  private val config: WardConfig,
  private val rifts: Rifts,
  private val riftConfig: RiftConfig,
  private val field: ManaField,
  private val residency: WorldObjectResidencyService,
  private val lootItems: LootItemEntitySpawner,
  private val items: ItemTemplateRegistry,
  private val provinces: ProvinceService,
  private val worldService: WorldService,
  private val events: ApplicationEventPublisher,
  private val out: OutMessageProcessor,
) : WardRites {

  override fun refusal(world: World, caster: EntityId): OpError? {
    val at = world.get(caster, Position::class)?.toVec3L() ?: return OpError.FACTION_NOT_SWORN
    val masterId = world.get(caster, Master::class)?.masterId ?: return OpError.FACTION_NOT_SWORN

    val beside = wardBeside(at)
    return when {
      beside != null -> if (beside.isFull) null else OpError.FACTION_WARD_NOT_FULL
      wards.all().any { it.ownerMasterId != masterId && metresBetween(it, at) <= config.radiusMetres } ->
        OpError.FACTION_WARD_TOO_CLOSE
      insideRiftPull(at) -> OpError.FACTION_WARD_IN_RIFT
      else -> null
    }
  }

  override fun raise(world: World, caster: EntityId): Boolean {
    val refusal = refusal(world, caster)
    if (refusal != null) {
      // The cast is paid by now, so at least the caster learns why nothing happened.
      world.get(caster, Account::class)?.let { out.sendToPlayer(it.accountId, OperationErrorSMSG(refusal)) }
      return false
    }

    val at = world.get(caster, Position::class)?.toVec3L() ?: return false
    val beside = wardBeside(at)
    if (beside != null) {
      empty(world, caster, beside)
      return true
    }

    val masterId = world.get(caster, Master::class)?.masterId ?: return false
    wards.all().filter { it.ownerMasterId == masterId }.forEach { takedown.takeDown(world, it) }
    residency.placeNow(world, wards.siteOf(wards.raise(at, masterId, capacityAt(at))))
    return true
  }

  private fun empty(world: World, caster: EntityId, ward: StoredWard) {
    val at = Vec3L(ward.x, ward.y, ward.z)
    items.idOf(MANA_CRYSTAL)?.let { lootItems.spawnLootItem(world, it, config.crystalsWhenFull, at) }
    ward.chargeMotes = 0.0
    ward.fullSinceSecond = 0
    wards.saveAll(listOf(ward))

    val voxel = worldService.config.voxelSize
    val province = provinces.provinceAt(ward.x * voxel, ward.y * voxel)?.index ?: return
    events.publishEvent(WardEmptiedEvent(province, caster, at))
  }

  private fun wardBeside(at: Vec3L): StoredWard? {
    return wards.all()
      .filter { Vec3L(it.x, it.y, it.z).distance(at) <= config.reachVoxels }
      .minByOrNull { Vec3L(it.x, it.y, it.z).distance(at) }
  }

  private fun insideRiftPull(at: Vec3L): Boolean {
    val voxel = worldService.config.voxelSize
    return rifts.active().any { rift ->
      hypot(rift.x - at.x * voxel, rift.y - at.y * voxel) <= riftConfig.pullRadiusOf(rift.phase, rift.stage)
    }
  }

  /** As much as lowering every cell of the ward's circle by [WardConfig.capacityDensity] would give. */
  private fun capacityAt(at: Vec3L): Double {
    val voxel = worldService.config.voxelSize
    val cells = synchronized(field) { field.cellsWithin(at.x * voxel, at.y * voxel, config.radiusMetres).size }
    return cells * config.capacityDensity / ManaField.DELTA_PER_MOTE
  }

  private fun metresBetween(ward: StoredWard, at: Vec3L): Double {
    val voxel = worldService.config.voxelSize
    return hypot((ward.x - at.x) * voxel, (ward.y - at.y) * voxel)
  }

  private companion object {
    const val MANA_CRYSTAL = "mana_crystal"
  }
}
