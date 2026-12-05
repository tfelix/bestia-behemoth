package net.bestia.zone.crafting.station

import net.bestia.zone.item.mining.MiningSkill
import net.bestia.zone.item.mining.ShaftOre
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.prop.StructureEntry
import org.springframework.stereotype.Component

/** Tells a mining shaft's owner how much ore is left in its reach and who digs it. Tick thread only, like [ShaftOre]. */
@Component
class MiningShaftSender(
  private val ore: ShaftOre,
  private val workers: StationWorkers,
  private val profiles: CrafterProfiles,
  private val mining: MiningSkill,
  private val outMessageProcessor: OutMessageProcessor,
) {

  /** Sends nothing while what the owner knows is still loading. */
  fun send(shaft: StructureEntry, opened: Boolean = false) {
    val accountId = shaft.ownerAccountId ?: return
    val knowledge = profiles.knowledgeOf(shaft.ownerMasterId) ?: return
    val reach = ShaftOre.reachAt(mining.levelOf(knowledge.skills))

    outMessageProcessor.sendToPlayer(
      accountId,
      MiningShaftSMSG(
        structureId = shaft.id,
        opened = opened,
        ore = reach?.let { ore.remainingInReach(shaft.id, shaft.position, it) }.orEmpty(),
        workerEntityId = workers.entityOf(shaft.id) ?: 0L,
        cannotMine = reach == null,
      )
    )
  }
}
