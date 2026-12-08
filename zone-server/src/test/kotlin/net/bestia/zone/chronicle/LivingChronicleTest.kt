package net.bestia.zone.chronicle

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.ArtifactKind
import net.bestia.worldgen.core.ArtifactRecord
import net.bestia.worldgen.core.Chronicle
import net.bestia.worldgen.core.EventKind
import net.bestia.worldgen.core.MonsterFate
import net.bestia.worldgen.core.MonsterOrigin
import net.bestia.worldgen.core.MonsterRecord
import net.bestia.worldgen.core.WorldBoss
import net.bestia.worldgen.core.SettlementRecord
import net.bestia.worldgen.core.ThreadKind
import net.bestia.worldgen.core.ThreadRecord
import net.bestia.zone.chronicle.persistence.WorldFact
import net.bestia.zone.chronicle.persistence.WorldFactRepository
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * A blade lies lost on a battlefield and its home temple wants it back. An oath of vengeance is open too, and
 * nothing here may touch it.
 */
class LivingChronicleTest {

  private val happened = ArrayList<WorldFact>()

  private val facts = mockk<WorldFactRepository> {
    every { findAllBySubjectTypeOrderById(any()) } answers { happened.filter { it.subjectType == firstArg<ActorType>() } }
    every { findAllBySubjectTypeAndSubjectIndexOrderById(ActorType.ARTIFACT, any()) } answers {
      happened.filter { it.subjectIndex == secondArg<Int>() }
    }
  }

  private val worldService = mockk<WorldService> {
    every { generated.world.chronicle } returns CHRONICLE
  }

  private var carrier: LivingChronicle.Doer? = null

  private val living = LivingChronicle(worldService, facts, mockk(), mockk(relaxed = true)) { carrier }

  @Test
  fun `before anything happens in play the history stands as it was generated`() {
    assertEquals(ArtifactWhereabouts.AtSite(BATTLEFIELD), living.whereaboutsOf(BLADE))
    assertEquals(
      setOf(ThreadKind.ARTIFACT_LOST, ThreadKind.ARTIFACT_AWAY, ThreadKind.VENGEANCE_UNFULFILLED, ThreadKind.BOSS_SEALED),
      living.openThreads().map { it.kind }.toSet(),
    )
  }

  @Test
  fun `a boss freed from its seal walks the world, and is sealed again by a ritual`() {
    val freed = happened(EventKind.MONSTER_AWOKE, listOf(WYRM_ACTOR))
    assertEquals(LivingThread(ThreadKind.BOSS_AT_LARGE, listOf(WYRM_ACTOR), sinceFact = freed.id), bossThread())

    val resealed = happened(EventKind.MONSTER_SEALED, listOf(WYRM_ACTOR))
    assertEquals(LivingThread(ThreadKind.BOSS_SEALED, listOf(WYRM_ACTOR, Actor(ActorType.SITE, SEAL)), sinceFact = resealed.id), bossThread())
  }

  @Test
  fun `a boss slain or caught in play has no story left`() {
    happened(EventKind.MONSTER_AWOKE, listOf(WYRM_ACTOR))
    happened(EventKind.MONSTER_SLAIN, listOf(WYRM_ACTOR), byMasterId = 9, byMasterName = "Ayla")
    assertEquals(null, bossThread())

    happened.clear()
    happened(EventKind.MONSTER_CAUGHT, listOf(WYRM_ACTOR), byMasterId = 9, byMasterName = "Ayla")
    assertEquals(null, bossThread())
  }

  @Test
  fun `an oath avenged or forgiven in play is settled`() {
    happened(EventKind.VENGEANCE_FULFILLED, OATH.actors, byMasterId = 9, byMasterName = "Ayla")
    assertEquals(null, living.openThreads().singleOrNull { it.kind == ThreadKind.VENGEANCE_UNFULFILLED })

    happened.clear()
    happened(EventKind.VENGEANCE_FORGIVEN, OATH.actors, byMasterId = 9, byMasterName = "Ayla")
    assertEquals(null, living.openThreads().singleOrNull { it.kind == ThreadKind.VENGEANCE_UNFULFILLED })
  }

  @Test
  fun `a hunted cult's story ends with the first master who shelters or exposes its faithful`() {
    every { worldService.generated.world.chronicle } returns chronicleOf(THREADS + CULT)
    assertEquals(CULT.actors, living.openThreads().single { it.kind == ThreadKind.CULT_PERSECUTED }.actors)

    happened(EventKind.CULT_WIPED_OUT, CULT.actors, byMasterId = 9, byMasterName = "Ayla")

    assertEquals(null, living.openThreads().singleOrNull { it.kind == ThreadKind.CULT_PERSECUTED })
  }

  @Test
  fun `a forgotten god is remembered once its helpers are named`() {
    every { worldService.generated.world.chronicle } returns chronicleOf(THREADS + GOD)
    assertEquals(GOD.actors, living.openThreads().single { it.kind == ThreadKind.FORGOTTEN_GOD }.actors)

    happened(EventKind.GOD_REMEMBERED, listOf(Actor(ActorType.DEITY, 1), Actor(ActorType.SETTLEMENT, 4)), byMasterId = 9, byMasterName = "Ayla")

    assertEquals(null, living.openThreads().singleOrNull { it.kind == ThreadKind.FORGOTTEN_GOD })
  }

  @Test
  fun `a house claimed in play has an heir`() {
    every { worldService.generated.world.chronicle } returns chronicleOf(THREADS + HOUSE)
    assertEquals(HOUSE.actors, living.openThreads().single { it.kind == ThreadKind.HOUSE_WITHOUT_HEIR }.actors)

    happened(EventKind.HOUSE_CLAIMED, HOUSE.actors, byMasterId = 9, byMasterName = "Ayla")

    assertEquals(null, living.openThreads().singleOrNull { it.kind == ThreadKind.HOUSE_WITHOUT_HEIR })
  }

  @Test
  fun `a fact about another figure leaves the oath open`() {
    happened(EventKind.VENGEANCE_FULFILLED, listOf(Actor(ActorType.FIGURE, 7)), byMasterId = 9, byMasterName = "Ayla")

    assertEquals(OATH.actors, living.openThreads().single { it.kind == ThreadKind.VENGEANCE_UNFULFILLED }.actors)
  }

  private fun bossThread(): LivingThread? {
    return living.openThreads().singleOrNull { it.kind == ThreadKind.BOSS_SEALED || it.kind == ThreadKind.BOSS_AT_LARGE }
  }

  @Test
  fun `a master who takes the blade ends the search, and the temple still wants it back`() {
    val taken = happened(EventKind.ARTIFACT_TAKEN, listOf(BLADE_ACTOR), byMasterId = 9, byMasterName = "Ayla")

    assertEquals(ArtifactWhereabouts.WithMaster(9, "Ayla"), living.whereaboutsOf(BLADE))
    assertEquals(
      listOf(
        LivingThread(ThreadKind.VENGEANCE_UNFULFILLED, OATH.actors, sinceEvent = OATH.since),
        LivingThread(SEALED_WYRM.kind, SEALED_WYRM.actors, sinceEvent = SEALED_WYRM.since),
        LivingThread(ThreadKind.ARTIFACT_AWAY, listOf(BLADE_ACTOR, HOME_ACTOR), sinceFact = taken.id),
      ),
      living.openThreads(),
    )
  }

  @Test
  fun `a blade that changed hands is with whoever carries it now`() {
    happened(EventKind.ARTIFACT_TAKEN, listOf(BLADE_ACTOR), byMasterId = 9, byMasterName = "Ayla")
    carrier = LivingChronicle.Doer(12, "Brann")

    assertEquals(ArtifactWhereabouts.WithMaster(12, "Brann"), living.whereaboutsOf(BLADE))
  }

  @Test
  fun `a blade nobody carries, such as one in storage, is still with whoever had it last`() {
    happened(EventKind.ARTIFACT_TAKEN, listOf(BLADE_ACTOR), byMasterId = 9, byMasterName = "Ayla")

    assertEquals(ArtifactWhereabouts.WithMaster(9, "Ayla"), living.whereaboutsOf(BLADE))
  }

  @Test
  fun `the blade enshrined in its home temple closes both of its stories`() {
    happened(EventKind.ARTIFACT_TAKEN, listOf(BLADE_ACTOR), byMasterId = 9, byMasterName = "Ayla")
    happened(EventKind.ARTIFACT_ENSHRINED, listOf(BLADE_ACTOR, HOME_ACTOR), byMasterId = 9, byMasterName = "Ayla")

    assertEquals(ArtifactWhereabouts.KeptAt(HOME), living.whereaboutsOf(BLADE))
    assertEquals(listOf(ThreadKind.VENGEANCE_UNFULFILLED, ThreadKind.BOSS_SEALED), living.openThreads().map { it.kind })
  }

  @Test
  fun `a destroyed blade lies on its battlefield again, and the search for it is open anew`() {
    happened(EventKind.ARTIFACT_TAKEN, listOf(BLADE_ACTOR), byMasterId = 9, byMasterName = "Ayla")
    val lost = happened(EventKind.ARTIFACT_LOST, listOf(BLADE_ACTOR, Actor(ActorType.SITE, BATTLEFIELD)))

    assertEquals(ArtifactWhereabouts.AtSite(BATTLEFIELD), living.whereaboutsOf(BLADE))
    assertEquals(
      LivingThread(ThreadKind.ARTIFACT_LOST, listOf(BLADE_ACTOR, Actor(ActorType.SITE, BATTLEFIELD)), sinceFact = lost.id),
      living.openThreads().single { it.kind == ThreadKind.ARTIFACT_LOST },
    )
  }

  @Test
  fun `a blade stolen from its home temple is with the thief, and the temple wants it back again`() {
    happened(EventKind.ARTIFACT_ENSHRINED, listOf(BLADE_ACTOR, HOME_ACTOR), byMasterId = 9, byMasterName = "Ayla")
    happened(EventKind.ARTIFACT_PLUNDERED, listOf(BLADE_ACTOR, HOME_ACTOR), byMasterId = 12, byMasterName = "Brann")

    assertEquals(ArtifactWhereabouts.WithMaster(12, "Brann"), living.whereaboutsOf(BLADE))
    assertEquals(setOf(ThreadKind.ARTIFACT_AWAY, ThreadKind.VENGEANCE_UNFULFILLED, ThreadKind.BOSS_SEALED), living.openThreads().map { it.kind }.toSet())
  }

  @Test
  fun `enshrined in another town it is found, but still away from home`() {
    happened(EventKind.ARTIFACT_ENSHRINED, listOf(BLADE_ACTOR, Actor(ActorType.SETTLEMENT, OTHER_TOWN)))

    assertEquals(ArtifactWhereabouts.KeptAt(OTHER_TOWN), living.whereaboutsOf(BLADE))
    assertEquals(
      setOf(ThreadKind.ARTIFACT_AWAY, ThreadKind.VENGEANCE_UNFULFILLED, ThreadKind.BOSS_SEALED),
      living.openThreads().map { it.kind }.toSet(),
    )
  }

  private fun happened(kind: EventKind, actors: List<Actor>, byMasterId: Long? = null, byMasterName: String? = null): WorldFact {
    return WorldFact(kind, actors, whereX = null, whereY = null, byMasterId, byMasterName, onDay = 3.0).also { happened += it }
  }

  private companion object {
    const val BLADE = 0
    const val BATTLEFIELD = 4
    const val HOME = 0
    const val OTHER_TOWN = 1
    val BLADE_ACTOR = Actor(ActorType.ARTIFACT, BLADE)
    val HOME_ACTOR = Actor(ActorType.SETTLEMENT, HOME)

    const val WYRM = 0
    const val SEAL = 5
    val WYRM_ACTOR = Actor(ActorType.MONSTER, WYRM)
    val SEALED_WYRM = ThreadRecord(ThreadKind.BOSS_SEALED, listOf(WYRM_ACTOR, Actor(ActorType.SITE, SEAL)), since = 50)

    val OATH = ThreadRecord(ThreadKind.VENGEANCE_UNFULFILLED, listOf(Actor(ActorType.FIGURE, 1), Actor(ActorType.FIGURE, 2)), since = 40)
    val HOUSE = ThreadRecord(ThreadKind.HOUSE_WITHOUT_HEIR, listOf(Actor(ActorType.FIGURE, 3), Actor(ActorType.CIV, 0)), since = 45)
    val CULT = ThreadRecord(ThreadKind.CULT_PERSECUTED, listOf(Actor(ActorType.CULT, 2), Actor(ActorType.CIV, 0)), since = 46)
    val GOD = ThreadRecord(ThreadKind.FORGOTTEN_GOD, listOf(Actor(ActorType.DEITY, 1), Actor(ActorType.SITE, 8)), since = 47)

    val THREADS = listOf(
      ThreadRecord(ThreadKind.ARTIFACT_LOST, listOf(BLADE_ACTOR, Actor(ActorType.SITE, BATTLEFIELD)), since = 30),
      ThreadRecord(ThreadKind.ARTIFACT_AWAY, listOf(BLADE_ACTOR, HOME_ACTOR), since = 30),
      OATH,
      SEALED_WYRM,
    )

    val CHRONICLE = chronicleOf(THREADS)

    fun chronicleOf(threads: List<ThreadRecord>) = Chronicle(
      startYear = 0,
      presentYear = 1000,
      events = emptyList(),
      civs = emptyList(),
      figures = emptyList(),
      artifacts = listOf(
        ArtifactRecord(
          BLADE, nameSeed = 1, ArtifactKind.BLADE, forgedYear = 200, forgedBy = 1, material = "iron", forgedAtNameSeed = 0,
          restingSite = BATTLEFIELD, provenance = listOf(30), homeTemple = HOME,
        )
      ),
      sites = emptyList(),
      settlements = listOf(standingTown(HOME), standingTown(OTHER_TOWN)),
      prunedEvents = 0,
      threads = threads,
      monsters = listOf(
        MonsterRecord(
          WYRM, WorldBoss.entries.first(), nameSeed = 3, MonsterOrigin.ANCIENT, originEvent = -1, awokeYear = 10, endedYear = 50,
          MonsterFate.SEALED, hero = -1, site = SEAL, trophy = -1,
        )
      ),
    )

    fun standingTown(index: Int): SettlementRecord {
      return SettlementRecord(
        index, foundedYear = 100, abandonedYear = 0, population = 300, wealth = 1.0, ownerCiv = 0, foundingCiv = 0,
        timesSacked = 0, wallYear = 0, wallPopulation = 0, nameSeed = 7, nameCulture = 0, formerNames = emptyList(),
        ruinCause = null, sites = emptyList(),
      )
    }
  }
}
