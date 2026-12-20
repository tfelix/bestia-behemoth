package net.bestia.zone.questgen.ecs

import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.BestiaTag
import net.bestia.zone.quest.QuestArea
import net.bestia.zone.questgen.persistence.StoredQuestPlan.State
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.plan.QuestPlan
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.text.TextArg
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.GroundOfThisNode
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.stream.ChunkCoords
import net.bestia.zone.world.stream.ChunkService
import net.bestia.zone.world.time.BestiaClock
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.util.concurrent.ConcurrentHashMap

/**
 * Raises the shade of a slayer on its field at night while somebody keeps an oath against it, and lays it at dawn.
 * One shade per running oath quest; one that was struck down rests until the next night. Its name tag names the
 * slayer. Off the tick; a restart raises the shades anew, and so does the node that gets the field's ground.
 */
@Component
class VengeanceShades(
  private val plans: StoredQuestPlanRepository,
  private val clock: BestiaClock,
  private val world: WorldView,
  private val spawner: BestiaEntitySpawner,
  private val bestias: BestiaCatalogue,
  private val worldService: WorldService,
  private val chunks: ChunkService,
  /** Null on a node that is alone. */
  private val ownGround: GroundOfThisNode? = null,
) {

  private class Shade(val slayer: String, val at: Vec3L, val level: Int)

  /** The shade that walks for each oath, by the id of its plan. */
  private val walking = ConcurrentHashMap<Long, EntityId>()

  private val struckDownTonight = ConcurrentHashMap.newKeySet<Long>()

  @Scheduled(fixedDelay = WALK_EVERY_MS, initialDelay = WALK_EVERY_MS)
  @Transactional(readOnly = true)
  fun walk() {
    val isNight = clock.now().isNight
    if (!isNight) {
      struckDownTonight.clear()
    }
    val awaited = if (isNight) awaited() else emptyMap()

    world.read {
      layDown(this, keep = awaited.keys)
      awaited.filterKeys { !walking.containsKey(it) && it !in struckDownTonight }
        .forEach { (planId, shade) -> walking[planId] = raise(this, shade) }
    }
  }

  private fun awaited(): Map<Long, Shade> {
    return plans.findAllByState(State.RUNNING)
      .filter { it.plan.seed.kind == QuestSeed.Kind.VENGEANCE }
      .mapNotNull { stored -> shadeOf(stored.plan)?.let { stored.id to it } }
      // Every node runs this, and a field has one shade.
      .filter { (_, shade) -> ownGround?.has(shade.at) ?: true }
      .toMap()
  }

  private fun shadeOf(plan: QuestPlan): Shade? {
    val field = plan.steps.map { it.objective }
      .firstOrNull { it.target?.kind == WorldTarget.Kind.SHADE }
      ?.area as? QuestArea.Around ?: return null
    val slayer = plan.title.args[ARG_SLAYER] as? TextArg.Name ?: return null
    val at = grounded(field) ?: return null

    return Shade(slayer.value, at, plan.suggestedLevel)
  }

  /** A shade whose oath was settled goes at once. A dead one rests, so the field is quiet until the next night. */
  private fun layDown(world: World, keep: Set<Long>) {
    for ((planId, id) in walking.entries.toList()) {
      val alive = world.isAlive(id)
      if (!alive) {
        struckDownTonight += planId
      } else if (planId in keep) {
        continue
      } else {
        world.destroy(id)
      }
      walking.remove(planId)
    }
  }

  private fun raise(world: World, shade: Shade): EntityId {
    val species = bestias.byIdentifier(SPECIES).id
    val id = spawner.spawnMob(world, species, shade.at, persistent = false, homePosition = shade.at, level = shade.level)
    world.add(id, BestiaTag(name = shade.slayer, ownerName = ""))

    return id
  }

  private fun grounded(field: QuestArea.Around): Vec3L? {
    val elevation = chunks.surfaceElevationAt(field.x, field.y) ?: return null

    return Vec3L(field.x, field.y, ChunkCoords.standingZ(worldService.config, elevation))
  }

  companion object {
    const val SPECIES = "vengeful_shade"

    private const val ARG_SLAYER = "slayer"
    private const val WALK_EVERY_MS = 60 * 1000L
  }
}
