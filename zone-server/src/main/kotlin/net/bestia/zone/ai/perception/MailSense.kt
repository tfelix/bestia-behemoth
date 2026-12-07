package net.bestia.zone.ai.perception

import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.MailCourier
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.identity.ecs.OwnedBestia
import org.springframework.stereotype.Component

/**
 * Notices a courier's work: sacks in its bag to carry to their office, or the post office in its area to take sacks
 * at. Sacks to carry undo the belief that it is done, so it sets out at once.
 */
@Component
class MailSense(private val mail: MailCourier = MailCourier.NONE) : Sense {

  override val name = "mail"

  override val intervalSeconds = 2f

  override val reads: ComponentClassSet = setOf(OwnedBestia::class) + mail.reads

  override fun sense(context: SenseContext) {
    val area = context.recall(BestiaDomain.COURIER_AREA) ?: return
    val run = mail.runFor(context.world, context.entityId, area)

    context.remember(BestiaDomain.MAIL_RUNS, listOfNotNull(run))
    if (run?.delivers == true) context.forget(BestiaDomain.MAIL_RAN)
  }
}
