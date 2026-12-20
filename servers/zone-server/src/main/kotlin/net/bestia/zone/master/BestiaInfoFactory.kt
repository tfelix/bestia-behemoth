package net.bestia.zone.master

import net.bestia.protocol.BestiaGeneticsProto
import net.bestia.zone.account.PlayerBestiaNotFoundException
import net.bestia.zone.bestia.IvReading
import net.bestia.zone.master.skill.BloodlineStudy
import net.bestia.zone.account.persistence.PlayerBestia
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.master.bestia.BestiaActivities
import net.bestia.zone.master.bestia.BestiaActivity
import net.bestia.zone.master.bestia.BestiaSighting
import net.bestia.zone.master.bestia.BestiasOnOtherNodes
import net.bestia.zone.account.persistence.PlayerBestiaRepository
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.ecs.core.EntityNotAliveException
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.message.SelfSMSG
import org.springframework.stereotype.Component

@Component
class BestiaInfoFactory(
  private val playerBestiaRepository: PlayerBestiaRepository,
  private val world: WorldView,
  private val bloodlineStudy: BloodlineStudy,
  private val activities: BestiaActivities,
  private val elsewhere: BestiasOnOtherNodes,
  private val ownedCells: OwnedCells,
) {

  /**
   * Every bestia [masterId] has out in the world: those of this node's world, which are [here], and those that
   * live on other nodes. Asks the other nodes, so never call it on the tick.
   */
  fun ofMaster(masterId: Long, here: Collection<ConnectionInfoService.PlayerEntity>): List<SelfSMSG.BestiaInfo> {
    val local = getBestiaInfo(here)
    if (ownedCells.ownsTheWholeWorld()) return local

    val known = here.mapTo(HashSet()) { it.playerBestiaId }
    val away = playerBestiaRepository.findAllByMasterIdAndStoredAtIsNull(masterId).filter { it.id !in known }
    if (away.isEmpty()) return local

    val seen = elsewhere.of(masterId).associateBy { it.playerBestiaId }
    val readsExactIvs = BloodlineStudy.readsExactIvs(bloodlineStudy.levelOf(masterId))
    val afar = away.mapNotNull { row -> (seen[row.id] ?: lastSaved(row))?.let { info(row, it, readsExactIvs) } }

    return (local + afar).sortedBy { it.playerBestiaId }
  }

  /**
   * For a bestia whose node did not answer: it is still the master's, so it stays in the list as it was saved.
   * Not for one on this node's ground. It is in no world now, and a list must not promise it.
   */
  private fun lastSaved(row: PlayerBestia): BestiaSighting? {
    val entityId = row.entityId ?: return null
    if (ownedCells.owns(row.position)) return null

    return BestiaSighting(row.id, entityId, row.level, row.position, activity = null)
  }

  private fun info(row: PlayerBestia, seen: BestiaSighting, readsExactIvs: Boolean): SelfSMSG.BestiaInfo {
    return info(row, seen.entityId, seen.level, seen.position, seen.activity, readsExactIvs)
  }

  private fun info(
    playerBestia: PlayerBestia,
    entityId: Long,
    level: Int,
    position: Vec3L,
    activity: BestiaActivity?,
    readsExactIvs: Boolean,
  ): SelfSMSG.BestiaInfo {
    return SelfSMSG.BestiaInfo(
      entityId = entityId,
      playerBestiaId = playerBestia.id,
      mobId = playerBestia.bestia.id.toInt(),
      name = playerBestia.name,
      level = level,
      position = position,
      sex = playerBestia.sex?.toBnet() ?: BestiaGeneticsProto.BestiaSex.BESTIA_SEX_UNKNOWN,
      ivs = IvReading(playerBestia.individualValues, readsExactIvs).toBnet(),
      origin = playerBestia.origin.toBnet(),
      originMasterName = playerBestia.originMasterName,
      activity = activity?.toBnet(),
    )
  }

  fun getBestiaInfo(playerEntities: Collection<ConnectionInfoService.PlayerEntity>): List<SelfSMSG.BestiaInfo> {
    val playerBestiasById = playerBestiaRepository.findAllById(playerEntities.map { it.playerBestiaId })
      .associateBy { it.id }
    // Every bestia here is one master's, and the reader is that master.
    val readsExactIvs = playerBestiasById.values.firstOrNull()?.master?.id
      ?.let { BloodlineStudy.readsExactIvs(bloodlineStudy.levelOf(it)) } ?: false

    // Sorted because the session hands over a set, and a client keys each slot's colour on its index.
    return playerEntities.sortedBy { it.playerBestiaId }.map { (playerBestiaId, entityId) ->
      val playerBestia = playerBestiasById[playerBestiaId]
        ?: throw PlayerBestiaNotFoundException(playerBestiaId)

      world.modify(entityId) { id ->
        val position = getOrThrow(id, Position::class).toVec3L()
        val level = getOrThrow(id, Level::class).level
        val activity = activities.of(this, id, playerBestia.aiConfig.job)

        info(playerBestia, entityId, level, position, activity, readsExactIvs)
      } ?: throw EntityNotAliveException(entityId)
    }
  }
}
