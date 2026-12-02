package net.bestia.zone.artificer.altar

import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.prop.PlayerStructureDestroyedEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/** An Enchantment Altar knocked down or left to decay sends the item on it back to its Magic Artisan, unbound. */
@Component
class EnchantmentAltarRemoval(
  private val bindings: BindingJobs,
  private val jobs: AsyncJobExecutor,
) {

  @EventListener
  fun onDestroyed(event: PlayerStructureDestroyedEvent) {
    if (event.kind != StaticEntityKind.ENCHANTMENT_ALTAR) return

    jobs.submit(event.structureId) { bindings.callOffAllAt(event.structureId) }
  }
}
