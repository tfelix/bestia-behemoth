package net.bestia.zone.ai.domain.bestia

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/**
 * How a bestia under COURIER orders runs the mail: it takes sealed sacks at the post office in its area and carries
 * them to their office. The post implements it, as it owns the sacks and the route board.
 */
interface MailCourier {

  val reads: ComponentClassSet
  val writes: ComponentClassSet

  /** Its mail work now: the office its sacks go to, else the office in [area] to take sacks at. Null for none. */
  fun runFor(world: World, bestiaId: EntityId, area: WorkArea): MailRun?

  /** At the run's office: hands the sacks in, or takes sacks there. The post decides in the background. */
  fun work(world: World, bestiaId: EntityId, run: MailRun)

  companion object {
    /** For a world without a post, such as a test that is not about it. */
    val NONE = object : MailCourier {
      override val reads: ComponentClassSet = emptySet()
      override val writes: ComponentClassSet = emptySet()
      override fun runFor(world: World, bestiaId: EntityId, area: WorkArea): MailRun? = null
      override fun work(world: World, bestiaId: EntityId, run: MailRun) = Unit
    }
  }
}

/** Where a courier goes next: the [office] by its settlement index, at its door [at]. [delivers] when it carries sacks there. */
data class MailRun(val office: Int, val at: Vec3L, val delivers: Boolean)
