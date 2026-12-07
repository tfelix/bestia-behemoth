package net.bestia.zone.questgen.ecs

import net.bestia.bus.contract.MapMarker
import net.bestia.bus.contract.MapMarkerStyle
import net.bestia.bus.contract.MapShape
import net.bestia.worldgen.core.GenRng
import net.bestia.zone.cartography.marker.MapMarkers
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.fact.ecs.KnownFacts
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.heirloom.Heirloom
import net.bestia.zone.heirloom.HeirloomItems
import net.bestia.zone.heirloom.Heirlooms
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.questgen.offer.QuestOffers
import net.bestia.zone.treasure.TreasureShimmerSMSG
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Helps a master find the fallen soldier whose heirloom they look for: a circle on their map around where he lies,
 * not centred on him, and a glint over him once they stand close. Until they carry the heirloom.
 */
@Component
class HeirloomSearchSystem(
  private val offers: QuestOffers,
  private val heirlooms: Heirlooms,
  private val items: HeirloomItems,
  private val markers: MapMarkers,
  private val out: OutMessageProcessor,
  private val worldService: WorldService,
) : System {
  override val phase = Phase.UPKEEP
  override val schedule: Schedule = Schedule.EverySeconds(SECONDS)

  override val reads: ComponentClassSet = setOf(Master::class, Account::class, Position::class, KnownFacts::class)
  override val writes: ComponentClassSet = emptySet()

  override fun update(world: World, deltaTime: Float) {
    if (!worldService.isLoaded) return
    val voxel = worldService.generated.config.voxelSize

    world.query(Master::class, Account::class, Position::class).each { id ->
      val masterId = get<Master>().masterId
      val accountId = get<Account>().accountId
      val position = get<Position>().toVec3L()
      val known = world.get(id, KnownFacts::class)
      val sought = offers.heirloomsHeldBy(masterId)
        .filter { known?.knows(QuestOffers.doneOf(it.planId)) != true }
        .mapNotNull { offer -> offer.plan.seed.fallen?.let { heirlooms.at(WorldTarget.remains(it.site, it.order)) } }
        .filter { !items.hasCopy(masterId, it) }

      val layer = "heirloom-$masterId"
      markers.replaceLayer(layer, sought.map { MapMarker("$layer:${it.site}/${it.order}", MapMarkerStyle.TREASURE, circleAround(it), masterId = masterId, accountId = accountId) })

      val metresX = (position.x + 0.5) * voxel
      val metresY = (position.y + 0.5) * voxel
      val near = sought.filter { hypot(it.at.x - metresX, it.at.y - metresY) <= GLINT_REACH }
      if (near.isNotEmpty()) {
        val spots = near.map { Vec3L(floor(it.at.x / voxel).toLong(), floor(it.at.y / voxel).toLong(), position.z) }
        out.sendToPlayer(accountId, TreasureShimmerSMSG(spots, SECONDS))
      }
    }
  }

  /** A circle that holds him, its centre off him by a family's own amount, so the middle is not the answer. */
  private fun circleAround(heirloom: Heirloom): MapShape.Circle {
    val angle = 2.0 * PI * GenRng.unit(GenRng.mix64(heirloom.ancestorSeed + 1))
    val off = CIRCLE_RADIUS * MAX_OFFSET * sqrt(GenRng.unit(GenRng.mix64(heirloom.ancestorSeed + 2)))

    return MapShape.Circle(heirloom.at.x + off * cos(angle), heirloom.at.y + off * sin(angle), CIRCLE_RADIUS)
  }

  private companion object {
    const val SECONDS = 2f
    const val CIRCLE_RADIUS = 50.0
    const val MAX_OFFSET = 0.6
    const val GLINT_REACH = 15.0
  }
}
