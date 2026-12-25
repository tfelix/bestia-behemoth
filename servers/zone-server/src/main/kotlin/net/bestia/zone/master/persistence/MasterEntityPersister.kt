package net.bestia.zone.master.persistence

import net.bestia.zone.persistence.SnapshotEpochs
import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.casting.ecs.SkillCooldowns
import net.bestia.zone.casting.portal.WarpMarks
import net.bestia.zone.item.profession.Professions
import net.bestia.zone.item.profession.Profession
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.account.SavePointService
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.skill.tree.MasterSkillTreeRegistry
import net.bestia.zone.master.skill.respec.SkillRespecs
import net.bestia.zone.identity.ecs.Master as MasterComponent
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.battle.ecs.exp.Exp
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.battle.ecs.status.BaseStatusValues
import net.bestia.zone.battle.ecs.status.SkillPoints
import net.bestia.zone.battle.ecs.status.StatusPoints
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.EntityPersister
import net.bestia.zone.persistence.PersistAndRemove
import net.bestia.zone.persistence.EntitySnapshot
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.account.persistence.LearnedSkill
import net.bestia.zone.account.persistence.LearnedSkillRepository
import net.bestia.zone.honor.HonorLedger
import net.bestia.zone.honor.ecs.Honor
import net.bestia.zone.skill.persistence.SkillRepository
import net.bestia.zone.util.EntityId
import net.bestia.zone.workexp.WorkExpLedger
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/** Mutable master state written back to the dedicated relational `master` table. */
data class MasterSnapshot(
  override val entityId: EntityId,
  val masterId: Long,
  val x: Long,
  val y: Long,
  val z: Long,
  val level: Int,
  val exp: Int,
  val workExpPaidUntil: Long,
  val skillPoints: Int,
  val statusPoints: Int,
  val strength: Int,
  val vitality: Int,
  val intelligence: Int,
  val dexterity: Int,
  val willpower: Int,
  val agility: Int,
  val currentHealth: Int?,
  val currentMana: Int?,
  /** Left the world dead, so the write-back resolves the respawn instead of storing where it fell. */
  val died: Boolean,
  /** Skill id to invested level, from `KnownSkills`. Null when the entity had none, so nothing is forgotten. */
  val learnedSkills: Map<Long, Int>?,
  val honor: HonorLedger,
  val atonements: Int = 0,
  val skillRespecs: Int = 0,
  val professions: List<Profession>,
  val warpMarks: List<Vec3L>,
  val faction: FactionMembership,
  /** Skill id to the epoch millis it is ready at, for the skills still cooling down. */
  val skillCooldowns: Map<Long, Long> = emptyMap(),
  /** Taken as it leaves the world: the logout, a disconnect or the end of its disconnect protection. */
  val leftWorld: Boolean = false,
) : EntitySnapshot {

  /** Keyed like every other write about this master, inventory included, so they land in order. */
  override val writeKey: Any
    get() {
      return masterId
    }
}

/**
 * Persists online player masters back into their `master` row and their learned skill levels. The only writer
 * of those columns while the master is online: a spend changes the components and lands here like any other
 * change. Masters are loaded on login via `MasterEntitySpawner`, so this persister does not participate in
 * startup rehydration ([loadsAtStartup] = false).
 */
@Component
class MasterEntityPersister(
  private val masterRepository: MasterRepository,
  private val learnedSkillRepository: LearnedSkillRepository,
  private val skillRepository: SkillRepository,
  private val skillTree: MasterSkillTreeRegistry,
  private val savePoints: SavePointService,
) : EntityPersister {

  override val kind = "master"
  override val loadsAtStartup = false

  override val reads: ComponentClassSet = setOf(
    MasterComponent::class, Position::class, Level::class, Exp::class, SkillPoints::class,
    StatusPoints::class, BaseStatusValues::class, Health::class, Mana::class, Dead::class, KnownSkills::class,
    Honor::class, SkillRespecs::class, Professions::class, WarpMarks::class, WorkExpLedger::class, FactionMembership::class, PersistAndRemove::class,
    SkillCooldowns::class,
  )

  override fun supports(world: World, id: EntityId): Boolean =
    world.has(id, MasterComponent::class)

  override fun snapshot(world: World, id: EntityId): EntitySnapshot? {
    val master = world.get(id, MasterComponent::class) ?: return null
    val pos = world.get(id, Position::class) ?: return null
    val level = world.get(id, Level::class)?.level ?: 1
    val exp = world.get(id, Exp::class)?.value ?: 0
    val skillPoints = world.get(id, SkillPoints::class)?.value ?: 0
    val statusPoints = world.get(id, StatusPoints::class)?.value ?: 0
    val baseStatusValues = world.get(id, BaseStatusValues::class)
    return MasterSnapshot(
      entityId = id,
      masterId = master.masterId,
      x = pos.x, y = pos.y, z = pos.z,
      level = level,
      exp = exp,
      workExpPaidUntil = world.get(id, WorkExpLedger::class)?.paidUntilMs ?: 0L,
      skillPoints = skillPoints,
      statusPoints = statusPoints,
      strength = baseStatusValues?.strength ?: 10,
      vitality = baseStatusValues?.vitality ?: 10,
      intelligence = baseStatusValues?.intelligence ?: 10,
      dexterity = baseStatusValues?.dexterity ?: 10,
      willpower = baseStatusValues?.willpower ?: 10,
      agility = baseStatusValues?.agility ?: 10,
      currentHealth = world.get(id, Health::class)?.current,
      currentMana = world.get(id, Mana::class)?.current,
      died = world.has(id, Dead::class),
      learnedSkills = world.get(id, KnownSkills::class)?.levels(),
      honor = world.get(id, Honor::class)?.ledger ?: HonorLedger(),
      atonements = world.get(id, Honor::class)?.atonements ?: 0,
      skillRespecs = world.get(id, SkillRespecs::class)?.count ?: 0,
      professions = world.get(id, Professions::class)?.held.orEmpty(),
      warpMarks = world.get(id, WarpMarks::class)?.spots.orEmpty(),
      faction = world.get(id, FactionMembership::class) ?: FactionMembership(),
      skillCooldowns = world.get(id, SkillCooldowns::class)?.pendingAt(System.currentTimeMillis()).orEmpty(),
      leftWorld = world.has(id, PersistAndRemove::class),
    )
  }

  @Transactional
  override fun persist(snapshots: List<EntitySnapshot>, epochs: SnapshotEpochs) {
    // Updated in id order: the rows stay locked until commit, and trade settlement locks masters in id order too.
    for (snap in snapshots.map { it as MasterSnapshot }.sortedBy { it.masterId }) {
      // Locked: inventory and party writes outside the write-behind still touch the same row.
      val master = masterRepository.findByIdForUpdate(snap.masterId)
      if (master == null) {
        LOG.warn { "Master ${snap.masterId} was not found, cannot persist it" }
        continue
      }
      val epoch = epochs.of(snap.entityId)
      if (master.handoverEpoch > epoch) {
        LOG.warn { "Not saving master ${snap.masterId} at epoch $epoch: another node saved it at ${master.handoverEpoch}" }
        continue
      }
      master.handoverEpoch = epoch
      if (snap.died) {
        // Dying and then leaving resolves the respawn on the way out, so the player does not
        // re-materialise on top of whatever killed them - and cannot sit out the death by quitting.
        master.currentPosition = savePoints.forMaster(master, near = Vec3L(snap.x, snap.y, snap.z))
        master.currentHealth = 1
      } else {
        master.currentPosition = Vec3L(snap.x, snap.y, snap.z)
        master.currentHealth = snap.currentHealth
      }
      master.currentMana = snap.currentMana
      master.level = snap.level
      master.exp = snap.exp
      master.workExpPaidUntil = snap.workExpPaidUntil
      master.skillPoints = snap.skillPoints
      master.statusPoints = snap.statusPoints
      master.strength = snap.strength
      master.vitality = snap.vitality
      master.intelligence = snap.intelligence
      master.dexterity = snap.dexterity
      master.willpower = snap.willpower
      master.agility = snap.agility
      master.honorEarned = snap.honor.earned
      master.honorDebt = snap.honor.debt
      master.honorLastLossAt = snap.honor.lastLossAt
      master.atonements = snap.atonements
      master.skillRespecs = snap.skillRespecs
      master.professions = Profession.stored(snap.professions)
      master.warpMarks = WarpMarks.encode(snap.warpMarks)
      master.skillCooldowns = SkillCooldowns.encode(snap.skillCooldowns)
      master.faction = snap.faction.faction
      master.factionSwornAt = snap.faction.swornAt
      master.unswornUntil = snap.faction.unswornUntil
      master.factionRankPoints = snap.faction.rankPoints
      master.persistedAtEpochMs = System.currentTimeMillis()
      if (snap.leftWorld) master.loggedOutAtEpochMs = master.persistedAtEpochMs
      masterRepository.save(master)
      snap.learnedSkills?.let { saveLearnedSkills(master, it) }
      LOG.debug { "Persisted master ${master.id} at ${master.currentPosition} (level ${master.level})" }
    }
  }

  /**
   * Deletes a tree skill the master no longer knows, which only a respec does. Skips a skill the tree no longer has,
   * whose row would only fail its foreign key, and leaves such rows alone.
   */
  private fun saveLearnedSkills(master: Master, levels: Map<Long, Int>) {
    val stored = learnedSkillRepository.findAllByMasterId(master.id).associateBy { it.skill.id }

    val forgotten = stored.filterKeys { it !in levels && skillTree.findBySkillId(it) != null }.values
    learnedSkillRepository.deleteAll(forgotten)

    for ((skillId, level) in levels) {
      if (skillTree.findBySkillId(skillId) == null) continue

      val row = stored[skillId]
      if (row == null) {
        learnedSkillRepository.save(LearnedSkill(skill = skillRepository.getReferenceById(skillId), level = level, master = master))
      } else if (row.level != level) {
        row.level = level
        learnedSkillRepository.save(row)
      }
    }
  }

  /** Masters are rehydrated on demand at login, not at startup. */
  override fun load(world: World, cells: CellSet) = Unit

  override fun read(cells: CellSet): Rehydration {
    return Rehydration.NOTHING
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
