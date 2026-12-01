package net.bestia.zone.ai.perception

import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.DeviceTending
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.prop.chest.ChestStorages
import org.springframework.stereotype.Component

/**
 * Notices a tender's work: its master's devices in its tend area that have something to take out, or that run low and
 * can be loaded from its bag or its job chest, nearest first. A device that wants it undoes the belief that it is
 * done, so it goes again.
 */
@Component
class TendSense(
  private val chests: ChestStorages,
  private val tending: DeviceTending = DeviceTending.NONE,
) : Sense {

  override val name = "tend"

  override val intervalSeconds = 2f

  override val reads: ComponentClassSet = setOf(OwnedBestia::class) + tending.reads

  override fun sense(context: SenseContext) {
    val area = context.recall(BestiaDomain.TEND_AREA) ?: return
    val chest = context.recall(BestiaDomain.JOB_CHEST)?.let { chests.contentsOf(it.structureId) }

    val devices = tending.needingCareIn(context.world, context.entityId, area, chest)
    context.remember(BestiaDomain.OPEN_DEVICES, devices)
    if (devices.isNotEmpty()) context.forget(BestiaDomain.TENDED)
  }
}
