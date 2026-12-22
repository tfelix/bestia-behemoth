package net.bestia.zone.webclient.query

import net.bestia.bus.contract.ZoneAnswer
import net.bestia.zone.account.persistence.LearnedSkillRepository
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.master.skill.MasterSkillListBuilder
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.skill.ecs.KnownSkills
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * A master as the web client sees it. A master being played is read where it stands; any other from its row,
 * which is as old as its last save.
 */
@Service
class MasterQueries(
  private val masters: MasterRepository,
  private val learnedSkills: LearnedSkillRepository,
  private val skillList: MasterSkillListBuilder,
  private val owned: OwnedMasters,
  private val connections: ConnectionInfoService,
  private val world: WorldView,
  private val plane: MapPlane,
) {

  @Transactional(readOnly = true)
  fun list(accountId: Long): ZoneAnswer.Masters {
    val playing = connections.activeMasterIdOf(accountId)

    return ZoneAnswer.Masters(
      masters.findAllByAccountIdOrderBySlot(accountId).map {
        ZoneAnswer.Masters.Master(it.id, it.slot, it.name, it.level, it.homeSettlementName, inWorld = it.id == playing)
      }
    )
  }

  @Transactional(readOnly = true)
  fun sheet(accountId: Long, masterId: Long): ZoneAnswer.Sheet? {
    val master = owned.find(accountId, masterId) ?: return null
    val live = if (connections.activeMasterIdOf(accountId) == masterId) livePosition(master.entityId) else null
    val position = live ?: master.currentPosition

    return ZoneAnswer.Sheet(
      id = master.id,
      name = master.name,
      level = master.level,
      exp = master.exp,
      skillPoints = master.skillPoints,
      statusPoints = master.statusPoints,
      strength = master.strength,
      vitality = master.vitality,
      intelligence = master.intelligence,
      dexterity = master.dexterity,
      willpower = master.willpower,
      agility = master.agility,
      currentHealth = master.currentHealth,
      home = master.homeSettlementName,
      eastMetres = plane.eastMetres(position),
      northMetres = plane.northMetres(position),
      inWorld = live != null,
      asOfEpochMs = if (live != null) System.currentTimeMillis() else master.persistedAtEpochMs,
      skills = skillsOf(master, isLive = live != null),
    )
  }

  /** The learned skills of the tree, without what gear or an Order lends a master who is playing. */
  private fun skillsOf(master: Master, isLive: Boolean): List<ZoneAnswer.Sheet.Skill> {
    val played = if (isLive) world.read { get(master.entityId, KnownSkills::class)?.levels() } else null
    val levels = played ?: learnedSkills.findAllByMasterId(master.id).associate { it.skill.id to it.level }

    return skillList.entriesFor(levels).filter { it.level > 0 }.map { ZoneAnswer.Sheet.Skill(it.skillId, it.level) }
  }

  private fun livePosition(entityId: Long): Vec3L? {
    return world.modify(entityId) { id -> get(id, Position::class)?.toVec3L() }
  }
}
