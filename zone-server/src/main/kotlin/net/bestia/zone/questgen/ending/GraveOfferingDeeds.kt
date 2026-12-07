package net.bestia.zone.questgen.ending

import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.observe.DeedFact
import net.bestia.zone.entity.observe.DeedObserver
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.session.ConnectionInfoService
import org.springframework.stereotype.Component

/** Reading a named grave is how a master lays an offering on it, see [GraveOfferings]. */
@Component
class GraveOfferingDeeds(
  private val offerings: GraveOfferings,
  private val jobs: AsyncJobExecutor,
  sessions: ConnectionInfoService,
  private val masters: MasterEntityResolver = MasterEntityResolver(sessions),
) : DeedObserver {

  override fun onDeed(world: World, deed: DeedFact) {
    if (deed.target.kind != WorldTarget.Kind.GRAVE || deed.deed != DeedFact.Deed.EXAMINED) {
      return
    }
    val masterId = masters.masterEntityOf(world, deed.actorId)?.let { world.get(it, Master::class) }?.masterId ?: return

    jobs.submit(masterId) { offerings.lay(masterId, deed.target) }
  }
}
