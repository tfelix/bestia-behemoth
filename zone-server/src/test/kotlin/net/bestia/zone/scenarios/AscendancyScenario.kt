package net.bestia.zone.scenarios

import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.chat.ChatSMSG
import net.bestia.zone.chat.ChatType
import net.bestia.zone.chat.net.ChatCMSG
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.faction.deed.CovenantWeeks
import net.bestia.zone.faction.deed.FactionDeed
import net.bestia.zone.faction.influence.FactionInfluence
import net.bestia.zone.faction.persistence.DeedTally
import net.bestia.zone.faction.persistence.DeedTallyRepository
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.repository.findByIdOrNull
import kotlin.test.assertEquals

/** A sworn master standing where its Order did the most deeds has the Order's Ascendancy, until a rival outdoes it. */
class AscendancyScenario : BestiaNoSocketScenario(autoClientConnect = false) {

  @Autowired
  private lateinit var connectionInfoService: ConnectionInfoService

  @Autowired
  private lateinit var masterRepository: MasterRepository

  @Autowired
  private lateinit var tallies: DeedTallyRepository

  @Autowired
  private lateinit var weeks: CovenantWeeks

  @Autowired
  private lateinit var influence: FactionInfluence

  @Autowired
  private lateinit var provinces: ProvinceService

  @Autowired
  private lateinit var worldService: WorldService

  @Autowired
  private lateinit var world: WorldView

  private val written = mutableListOf<DeedTally>()

  @AfterAll
  fun cleanUp() {
    // The Spring context is shared with every other scenario: no master may stay sworn, no province dominated.
    runCatching { command("/faction leave") }
    masterRepository.findByIdOrNull(testData.account1.masterIds.first())?.let {
      it.faction = null
      it.factionSwornAt = null
      it.unswornUntil = null
      it.factionRankPoints = 0
      masterRepository.save(it)
    }
    tallies.deleteAll(written)
    influence.refresh()
  }

  @Test
  fun `Eternity's master has Ascendancy in a province Eternity dominates, and loses it to Chaos's deeds`() {
    val master = swearToEternity()
    val province = provinceOf(master)

    record(FactionDeed.RIFT_SEALED, province, points = 10)
    await { assertEquals(true, holdsAscendancy(master)) }

    record(FactionDeed.RIFT_KINDLED, province, points = 20)
    await { assertEquals(false, holdsAscendancy(master)) }
  }

  private fun swearToEternity(): EntityId {
    clientPlayer1.connect(testData.account1.masterIds.first())
    await { connectionInfoService.getSelectedMasterEntityId(clientPlayer1.connectedPlayerId) }
    command("/faction swear eternity")
    await {
      val answer = clientPlayer1.tryGetLastReceived(ChatSMSG::class)?.text.orEmpty()
      assert(answer.startsWith("Sworn to the Order")) { "unexpected answer: $answer" }
    }

    return connectionInfoService.getSelectedMasterEntityId(clientPlayer1.connectedPlayerId)
  }

  private fun provinceOf(master: EntityId): Int {
    val at = world.modify(master) { id -> get(id, Position::class)!!.toVec3L() }!!
    val voxel = worldService.config.voxelSize

    return provinces.provinceAt(at.x * voxel, at.y * voxel)!!.index
  }

  /** What the deed ledger would hold after the deed, read again as a credited deed does. */
  private fun record(deed: FactionDeed, province: Int, points: Long) {
    written += tallies.save(DeedTally(deed.faction!!, deed, province, weeks.current(), points))
    influence.refresh()
  }

  private fun holdsAscendancy(master: EntityId): Boolean? {
    return world.modify(master) { id -> get(id, StatusEffects::class)?.hasEffect(StatusEffectId.ETERNITY_ASCENDANCY.id) }
  }

  private fun command(text: String) {
    clientPlayer1.sendMessage(ChatCMSG(playerId = clientPlayer1.connectedPlayerId, type = ChatType.COMMAND, text = text))
  }
}
