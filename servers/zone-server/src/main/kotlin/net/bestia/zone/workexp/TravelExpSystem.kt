package net.bestia.zone.workexp

import kotlin.math.roundToLong
import net.bestia.zone.config.WorkExpConfig
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component as SpringComponent
import kotlin.math.floor
import kotlin.math.hypot

/**
 * Pays masters and their bestias for the ground they cover on the map, by the kilometre and the same at every level.
 * See `bestia-docs/content/docs/mechanics/bestias/bestia.md`, Environment Interaction.
 *
 * Distance is read off the position every few seconds, flat on the map, so climbing a hill pays as much as walking
 * round it. A jump faster than anyone walks was a teleport or a respawn and pays nothing; a corpse does not walk. The EXP is taxed like a kill's.
 *
 * Not drawn from the effort bank: walking is not work, and a kilometre is too little to farm.
 */
@SpringComponent
class TravelExpSystem(
  private val config: WorkExpConfig,
  private val payout: ExpPayout,
  private val worldService: WorldService,
  private val gameLog: GameLog = GameLog.SILENT,
) : System {

  private val metresPerExp = if (config.travelExpPerKm > 0) METRES_PER_KM / config.travelExpPerKm else Double.MAX_VALUE

  override val phase = Phase.UPKEEP
  override val schedule: Schedule = Schedule.EverySeconds(BEAT_SECONDS)
  override val reads: ComponentClassSet = setOf(Position::class, Master::class, OwnedBestia::class) + payout.reads
  override val writes: ComponentClassSet = setOf(Odometer::class) + payout.writes

  override fun update(world: World, deltaTime: Float) {
    if (config.travelExpPerKm <= 0) return

    val travellers = ArrayList<EntityId>()
    world.query(Master::class, Position::class).each { travellers.add(it) }
    world.query(OwnedBestia::class, Position::class).each { travellers.add(it) }

    // Read per beat: the world is loaded after this system is built.
    val metresPerVoxel = worldService.config.voxelSize
    val maxMetres = config.travelMaxMetresPerSecond * deltaTime
    travellers.forEach { read(world, it, metresPerVoxel, maxMetres) }
  }

  private fun read(world: World, id: EntityId, metresPerVoxel: Double, maxMetres: Double) {
    val position = world.get(id, Position::class) ?: return
    val odometer = world.get(id, Odometer::class)
    if (odometer == null) {
      world.add(id, Odometer(position.x, position.y))
      return
    }

    val metres = hypot((position.x - odometer.x).toDouble(), (position.y - odometer.y).toDouble()) * metresPerVoxel
    odometer.x = position.x
    odometer.y = position.y
    if (metres > maxMetres) return

    countWalked(world, id, metres)
    odometer.metres += metres
    val exp = floor(odometer.metres / metresPerExp)
    if (exp < 1.0) return

    odometer.metres -= exp * metresPerExp
    payout.pay(world, id, exp.toInt())
  }

  /** The master's own feet only: what its bestias walk is theirs. */
  private fun countWalked(world: World, id: EntityId, metres: Double) {
    val masterId = world.get(id, Master::class)?.masterId ?: return
    val walked = metres.roundToLong()
    if (walked > 0) gameLog.record(GameEvent(GameEventKind.TRAVELLED, masterId, amount = walked))
  }

  private companion object {
    const val BEAT_SECONDS = 5f
    const val METRES_PER_KM = 1000.0
  }
}
