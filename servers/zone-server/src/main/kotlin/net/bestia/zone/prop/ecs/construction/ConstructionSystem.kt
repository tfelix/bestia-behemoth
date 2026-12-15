package net.bestia.zone.prop.ecs.construction

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.battle.ecs.status.LabourLedger
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.PropVitality
import net.bestia.zone.entity.ecs.StaticSync
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.entity.ecs.WorldObjectIdentity
import net.bestia.zone.util.EntityId
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.PlayerStructureService
import net.bestia.zone.prop.PropKindRegistry
import net.bestia.zone.workexp.WorkExpService
import net.bestia.zone.workexp.WorkKind
import org.springframework.stereotype.Component as SpringComponent
import kotlin.math.roundToInt

/**
 * Puts work into every construction site somebody is standing at, and finishes the ones that are done.
 *
 * In the actions phase, beside [net.bestia.zone.crafting.ecs.CraftingSystem] because it is the same kind of
 * thing, and so **before** `WorldObjectResidencySystem` because finishing a site raises a static prop: the residency
 * drain is what announces the new column, and it has to run after this in the same tick rather than a tick
 * later.
 *
 * ### Progress is work, not time
 *
 * Unlike a cast or a craft, nothing here advances on its own. A site with no builder holds exactly where it
 * is - which is why [ConstructionSite] is a [net.bestia.zone.sync.Countdown] that this system counts down
 * by hand, and why its message carries an `active` flag the client needs in order to know whether to keep
 * animating.
 */
@SpringComponent
class ConstructionSystem(
  private val structures: PlayerStructureService,
  private val registry: PlayerStructureRegistry,
  private val propKinds: PropKindRegistry,
  completions: List<SiteCompletion>,
  private val labour: LabourLedger = LabourLedger(),
  /** Null in a test that does not look at EXP. */
  private val workExp: WorkExpService? = null,
) : System {

  private val completionByKind = completions.associateBy { it.kind }
  override val phase = Phase.ACTIONS

  override val reads: ComponentClassSet = setOf(Position::class, Dead::class, ProgressCap::class) + SiteWorkers.READS +
    workExp?.reads.orEmpty()

  /**
   * The last five are what [PlayerStructureService.completeConstruction] puts on the *static prop* it raises,
   * through `WorldObjectResidencyService`. Declared because the scheduler looks at nothing else to decide what
   * may run alongside what, and a system that quietly writes a component it never named conflicts with nobody.
   */
  override val writes: ComponentClassSet = setOf(
    ConstructionSite::class,
    Building::class,
    Health::class,
    PropPose::class,
    StaticVisual::class,
    PropVitality::class,
    WorldObjectIdentity::class,
    StaticSync::class,
    PlayerStructureIdentity::class
  ) + completions.flatMap { it.writes } + workExp?.writes.orEmpty()

  override fun update(world: World, deltaTime: Float) {
    val workersPerSite = HashMap<EntityId, MutableList<EntityId>>()
    var abandoned: MutableList<EntityId>? = null

    world.query(Building::class).each { workerId ->
      val siteId = get<Building>().siteEntityId

      if (canWorkOn(world, workerId, siteId)) {
        workersPerSite.getOrPut(siteId) { ArrayList() }.add(workerId)
        labour.record(workerId, deltaTime)
      } else {
        (abandoned ?: mutableListOf<EntityId>().also { abandoned = it }).add(workerId)
      }
    }

    // A builder who walked off, died, or outlived their site simply stops. The site keeps what they put in.
    abandoned?.forEach { world.remove(it, Building::class) }

    // Collected first so completing one does not mutate what is being iterated.
    var completed: MutableList<Pair<EntityId, ConstructionSite>>? = null

    world.query(ConstructionSite::class).each { siteId ->
      val site = get<ConstructionSite>()
      val workLeft = world.get(siteId, ProgressCap::class)?.let { site.secondsUntil(it.share) } ?: Float.MAX_VALUE
      val builders = if (workLeft > 0f) workersPerSite[siteId].orEmpty() else emptyList()
      val workers = builders.size

      site.active = workers > 0
      if (workers == 0) return@each

      // Linear in the number of builders: two people raise a workbench in half the time. The per-worker rate
      // is where a skill or a buff will eventually multiply.
      val worked = minOf(deltaTime * workers, workLeft, site.remainingSeconds)
      site.work(worked)
      payBuilders(world, builders, worked)
      rampHealth(world, siteId, site)

      if (site.hasElapsed()) {
        (completed ?: mutableListOf<Pair<EntityId, ConstructionSite>>().also { completed = it }).add(siteId to site)
      } else if (site.isPersistDue) {
        registry.updateProgress(site.structureId, site.remainingSeconds)
        site.markPersisted()
      }
    }

    completed?.forEach { (siteId, site) ->
      LOG.debug { "Construction of structure ${site.structureId} (${site.kind}) finished" }
      val completion = completionByKind[site.kind]
      if (completion != null) {
        completion.complete(world, siteId, site)
      } else {
        structures.completeConstruction(world, siteId, site)
      }
    }
  }

  /**
   * Each builder is paid the share of the work they put in, so a crowd raises a site faster but earns no more from it
   * than one builder would. Work held back by a [ProgressCap] put nothing in, and pays nothing.
   */
  private fun payBuilders(world: World, builders: List<EntityId>, worked: Float) {
    val exp = workExp ?: return
    val each = worked.toDouble() / builders.size
    builders.forEach { exp.award(world, it, each, WorkKind.CONSTRUCTION) }
  }

  /**
   * Health rises with the work, so a site is trivially wrecked on the first day and solid on the last.
   *
   * Damage already taken is carried across rather than healed away: `CurMax` clamps `current` down with `max`
   * but never raises it, so assigning the new ceiling alone would leave a finished workbench on one hit point.
   */
  private fun rampHealth(world: World, siteId: EntityId, site: ConstructionSite) {
    val health = world.get(siteId, Health::class) ?: return

    val finalHp = propKinds.of(site.kind).maxHp
    val ceiling = (ConstructionSite.START_HP + (finalHp - ConstructionSite.START_HP) * site.progress)
      .roundToInt()
      .coerceAtLeast(ConstructionSite.START_HP)

    if (ceiling == health.max) return

    val missing = health.max - health.current
    health.max = ceiling
    health.current = (ceiling - missing).coerceAtLeast(1)
  }

  private fun canWorkOn(world: World, workerId: EntityId, siteId: EntityId): Boolean {
    if (!world.isAlive(siteId) || world.get(siteId, ConstructionSite::class) == null) return false
    if (world.has(workerId, Dead::class)) return false
    if (!SiteWorkers.mayWork(world, workerId, siteId)) return false

    val worker = world.get(workerId, Position::class)?.toVec3L() ?: return false
    val site = world.get(siteId, Position::class)?.toVec3L() ?: return false

    // The reach to build is the reach to craft at the finished thing, which is the one number `skills.yml`
    // already gives the client for aiming.
    return worker.distance(site) <= PlayerStructureService.RANGE_TILES
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
