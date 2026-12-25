package net.bestia.zone.crafting.station

import net.bestia.zone.prop.CollectPropIntentSystem
import net.bestia.zone.battle.ecs.status.LabourLedger
import net.bestia.zone.bestia.diary.BestiaNews
import net.bestia.zone.bestia.diary.BestiaHappened
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.CarryCheck
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ObtainItemIntentSystem
import net.bestia.zone.item.mining.MiningSkill
import net.bestia.zone.item.mining.ShaftOre
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.station.WorkAssignment
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.anchor.SimulationAnchor
import org.springframework.stereotype.Component as SpringComponent

/**
 * Lets every bestia with a [WorkAssignment] at a mining shaft dig the ore below it, while it stands at the shaft.
 * The ore goes into its bag.
 *
 * How deep and how fast it digs is the master's Mining. A shaft with nothing left in reach lets its miner go.
 */
@SpringComponent
class ShaftWorkSystem(
  private val structures: PlayerStructureRegistry,
  private val workers: StationWorkers,
  private val profiles: CrafterProfiles,
  private val mining: MiningSkill,
  private val ore: ShaftOre,
  private val shaftWindow: MiningShaftSender,
  private val news: BestiaNews = BestiaNews { },
  private val labourLedger: LabourLedger = LabourLedger(),
) : System {

  override val phase = Phase.ITEMS

  // Both move workers on and off their work. Before the grant path, like the stations, for what reads the bag.
  override val after = setOf(StationWorkSystem::class)
  override val before = setOf(ObtainItemIntentSystem::class, CollectPropIntentSystem::class)
  override val reads: ComponentClassSet =
    setOf(Position::class, Inventory::class, CarryCapacity::class, AiAgent::class, Master::class, KnownSkills::class)
  override val writes: ComponentClassSet = setOf(WorkAssignment::class, SimulationAnchor::class)

  /** Shaft id -> seconds of labour put in towards the next carve. Below zero after a carve that took much ore. */
  private val labour = HashMap<Long, Float>()

  private var secondsUntilForgetting = 0f

  override fun update(world: World, deltaTime: Float) {
    forgetGoneShafts(deltaTime)

    // Collected first: a shaft dug out takes the component off its miner.
    val assignments = world.query(WorkAssignment::class).map { id -> id to get<WorkAssignment>().structureId }
    assignments.forEach { (miner, structureId) ->
      shaftWorkedBy(world, miner, structureId)?.let { shaft -> work(world, miner, shaft, deltaTime) }
    }
  }

  private fun forgetGoneShafts(deltaTime: Float) {
    secondsUntilForgetting -= deltaTime
    if (secondsUntilForgetting > 0f) return

    secondsUntilForgetting = FORGET_GONE_SHAFTS_EVERY_SECONDS
    val standing = structures.ofKind(StaticEntityKind.MINING_SHAFT).map { it.id }.toSet()
    labour.keys.retainAll(standing)
    ore.keepOnly(standing)
  }

  /** Null for a worker of a station or a breeding farm, which are bound the same way. */
  private fun shaftWorkedBy(world: World, miner: EntityId, structureId: Long): StructureEntry? {
    val shaft = structures.of(structureId) ?: return null
    if (shaft.kind != StaticEntityKind.MINING_SHAFT || shaft.isUnderConstruction) return null

    return shaft.takeIf { workers.workerOf(world, it) == miner }
  }

  private fun work(world: World, miner: EntityId, shaft: StructureEntry, deltaTime: Float) {
    if (!workers.isInReach(world, miner, shaft)) return

    val level = miningLevelOf(world, shaft) ?: return
    val reach = ShaftOre.reachAt(level)
    if (reach == null || !ore.hasOre(shaft.id, shaft.position, reach)) {
      letGo(world, shaft)
      return
    }
    if (!CarryCheck.fits(world, miner, ROOM_TO_DIG)) {
      askToEmptyBag(world, miner)
      return
    }

    val secondsPerVoxel = secondsPerVoxelAt(level)
    val done = (labour[shaft.id] ?: 0f) + deltaTime
    if (done < secondsPerVoxel) {
      labour[shaft.id] = done
      return
    }

    val dug = ore.dig(shaft.id, shaft.position, reach, shaft.ownerAccountId ?: NO_ACCOUNT, miner)
    labour[shaft.id] = done - dug * secondsPerVoxel
    labourLedger.record(miner, dug * secondsPerVoxel)
    if (dug > 0) shaftWindow.send(shaft)
  }

  /** A shaft dug out, or a master who cannot mine: its miner goes back to its area and looks for another. */
  private fun letGo(world: World, shaft: StructureEntry) {
    shaft.workerBestiaId?.let { worker ->
      news.tell(
        BestiaHappened(this, shaft.ownerMasterId, worker, BestiaHappened.Kind.WORK_PAUSED, place = shaft.kind.name, reason = NO_ORE)
      )
    }
    workers.unassign(world, shaft.id)
    labour.remove(shaft.id)
    shaftWindow.send(shaft)
  }

  /** The master's Mining, kept for while they are away. Null while it is still loading. */
  private fun miningLevelOf(world: World, shaft: StructureEntry): Int? {
    workers.playingOwnerOf(shaft)?.let { profiles.remember(world, it) }

    return profiles.knowledgeOf(shaft.ownerMasterId)?.let { mining.levelOf(it.skills) }
  }

  /** Tells a miner its bag is too full for the next carve, so it carries the ore to the chest first. */
  private fun askToEmptyBag(world: World, workerId: EntityId) {
    val memory = world.get(workerId, AiAgent::class)?.memory ?: return
    memory.set(BestiaDomain.NO_ROOM_FOR_PRODUCT, true, BestiaDomain.NO_ROOM_FOR_PRODUCT.retain)
  }

  companion object {
    /** Labour for one ore voxel, about two lumps, before Mining. Slow, because what comes out is the world's money. */
    const val BASE_SECONDS_PER_VOXEL = 300f

    /** Each level of Mining takes this share off [BASE_SECONDS_PER_VOXEL]. */
    const val TIME_CUT_PER_LEVEL = 0.1f

    /**
     * Room a miner needs in its bag before the next carve: two lumps of gold. A carve through a rich vein can bring
     * more, and what does not fit falls at its feet.
     */
    const val ROOM_TO_DIG = 700

    /** Why a miner stopped, in its diary: nothing left in reach. */
    const val NO_ORE = "NO_ORE"

    private const val FORGET_GONE_SHAFTS_EVERY_SECONDS = 60f

    /** A shaft whose owner has no account on record yet. Only what the carve is logged under. */
    private const val NO_ACCOUNT = 0L

    fun secondsPerVoxelAt(miningLevel: Int): Float {
      return BASE_SECONDS_PER_VOXEL * (1f - TIME_CUT_PER_LEVEL * miningLevel).coerceAtLeast(TIME_CUT_PER_LEVEL)
    }
  }
}
