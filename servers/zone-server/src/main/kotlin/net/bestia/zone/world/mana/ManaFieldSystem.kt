package net.bestia.zone.world.mana

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.ServerJobKey
import org.springframework.stereotype.Component

/**
 * Lets the Wounds pour and the mana field creep, leak and drain once a minute, then settles the tiers, see
 * [ManaFieldPass]. It walks only the tiles that hold a change, so a world without Wounds that nobody touched costs
 * nothing. Touches no component.
 */
@Component
class ManaFieldSystem(
  private val pass: ManaFieldPass,
  private val tierListeners: List<ManaTierListener>,
  private val jobs: AsyncJobExecutor,
  private val worldView: WorldView,
  private val share: ManaFieldShare = ManaFieldShare.ALONE,
) : System {

  override val phase = Phase.UPKEEP

  override val schedule: Schedule = Schedule.EverySeconds(60f)

  override val reads: ComponentClassSet = emptySet()

  override val writes: ComponentClassSet = emptySet()

  override fun update(world: World, deltaTime: Float) {
    // One key, so a pass never starts before the last one has ended.
    jobs.submit(PASS) {
      val settled = pass.run(deltaTime.toDouble())
      if (settled.isNotEmpty()) worldView.post { tell(this, settled) }
    }
  }

  /** On the tick: listeners tell the towns and raise scars. */
  private fun tell(world: World, settled: List<ManaTiers.Change>) {
    val changes = settled.filter { share.actsAt(it.cell.centreX, it.cell.centreY) }
    if (changes.isNotEmpty()) tierListeners.forEach { it.onTiersChanged(world, changes) }
  }

  private companion object {
    val PASS = ServerJobKey("mana-field-pass")
  }
}
