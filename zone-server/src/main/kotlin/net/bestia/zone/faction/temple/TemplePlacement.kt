package net.bestia.zone.faction.temple

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.core.Faction
import net.bestia.worldgen.place.Province
import net.bestia.zone.battle.ProtectedZones
import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component
import kotlin.math.hypot

/** Where a member may put down a Cornerstone, see factions.md#raising-a-temple. Tick thread. */
@Component
class TemplePlacement(
  private val temples: TempleRegistry,
  private val provinces: ProvinceService,
  private val protectedZones: ProtectedZones,
  private val worldService: WorldService,
  private val config: FactionConfig,
) {

  /** Null where the Cornerstone may go down; [at] in voxels. A [citadel] keeps the temple rules too. */
  fun refusal(world: World, master: EntityId, at: Vec3L, citadel: Boolean = false): OpError? {
    val faction = world.get(master, FactionMembership::class)?.faction ?: return OpError.FACTION_NOT_SWORN
    if (citadel) {
      citadelRefusal(faction)?.let { return it }
    }
    val voxel = worldService.config.voxelSize
    val province = provinces.provinceAt(at.x * voxel, at.y * voxel) ?: return OpError.REQUEST_REFUSED
    val limits = config.temples

    return when {
      provinces.isSanctuary(province) -> OpError.TEMPLE_IN_SANCTUARY
      protectedZones.covers(at) -> OpError.IN_PROTECTED_ZONE
      temples.all().any { it.faction == faction && it.provinceIndex == province.index } -> OpError.TEMPLE_ONE_PER_PROVINCE
      temples.all().any { metresBetween(it.at, at) < limits.minTempleDistanceMetres } -> OpError.TEMPLE_TOO_CLOSE_TO_TEMPLE
      isNearTown(province, at) -> OpError.TEMPLE_TOO_CLOSE_TO_TOWN
      else -> null
    }
  }

  /** Whether the Order may raise its citadel at all: enough temples stand, and it has none yet. */
  fun citadelRefusal(faction: Faction): OpError? {
    val own = temples.all().filter { it.faction == faction }
    return when {
      own.any { it.citadel } -> OpError.CITADEL_EXISTS
      own.count { it.standing } < config.temples.citadelNeedsTemples -> OpError.CITADEL_NEEDS_TEMPLES
      else -> null
    }
  }

  fun provinceOf(at: Vec3L): Int? {
    val voxel = worldService.config.voxelSize
    return provinces.provinceAt(at.x * voxel, at.y * voxel)?.index
  }

  /** A province grew from its town when it has one: the seat is the town's centre. */
  private fun isNearTown(province: Province, at: Vec3L): Boolean {
    if (province.seat.kind != Province.SeatKind.CITY && province.seat.kind != Province.SeatKind.TOWN) {
      return false
    }
    val voxel = worldService.config.voxelSize
    val town = province.seat.position

    return hypot(at.x * voxel - town.x, at.y * voxel - town.y) < config.temples.minTownDistanceMetres
  }

  private fun metresBetween(a: Vec3L, b: Vec3L): Double {
    return a.distance(b) * worldService.config.voxelSize
  }
}
