package net.bestia.zone.questgen.seed

import com.fasterxml.jackson.annotation.JsonIgnore
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.zone.townsfolk.rumour.RumourKind

/**
 * A reason for a quest that the game can show: an open story of the history, a real shortage, a damaged roof.
 * The planner turns one seed into at most one plan.
 */
data class QuestSeed(
  val kind: Kind,
  /** What the quest is about. A seed is known by its kind and its subject. */
  val subject: Actor,
  /** Everything else the cause names, such as the site an artifact lies in. */
  val others: List<Actor> = emptyList(),
  val uniqueness: Uniqueness,
  /** What is lacking, for a seed that is about goods. */
  val need: Need? = null,
  /** What a seed about news carries. */
  val news: News? = null,
  /** The fallen soldier whose family wants back what he carried, for a seed about an heirloom. */
  val fallen: Fallen? = null,
  /** What raising a thing again takes, each brought on its own: for a fallen idol, stone and its god's good. */
  val materials: List<Need> = emptyList(),
) {

  /**
   * The town that asks, for a request on the boards: the town it is about, but for an idol the town that keeps the
   * idol's god, and for a forgotten god the temple town nearest its shrine. Null for a seed about anything else.
   */
  @get:JsonIgnore
  val askingTown: Int?
    get() = when (kind) {
      Kind.IDOL_RESTORE -> others.firstOrNull()?.index
      Kind.FORGOTTEN_GOD -> others.getOrNull(1)?.index
      else -> subject.index.takeIf { subject.type == ActorType.SETTLEMENT }
    }

  /** Where the fallen idol lies that a seed raises: a ruined town, or a cult's sanctuary. Null for other seeds. */
  @get:JsonIgnore
  val shrine: Actor?
    get() = when (kind) {
      Kind.IDOL_RESTORE -> subject
      Kind.FORGOTTEN_GOD -> others.firstOrNull()
      else -> null
    }

  /** A seed is known by its kind and its subject, and an heirloom also by its soldier: a town lost many. */
  @get:JsonIgnore
  val identity: Triple<Kind, Actor, Fallen?>
    get() = Triple(kind, subject, fallen)

  /** @param order which of the fallen of [site] he is */
  data class Fallen(val site: Int, val order: Int)

  /** @param rumourId the rumour as the town that tells it holds it */
  data class News(val rumourId: Long, val kind: RumourKind)

  data class Need(val itemId: Long, val amount: Int)


  /** One per quest shape. Each has its motif in `quest-motifs.yml`. */
  enum class Kind(
    /** True for a cause of the live world, which is looked at anew each round. A story of the history stays as it is. */
    val isLive: Boolean = true,
    /** True when the quest itself ends with its cause, not only the offer: there is nothing left to do. */
    val endsWithItsCause: Boolean = false,
  ) {
    /** An artifact nobody holds and nobody laid to rest. */
    LOST_RELIC(isLive = false),

    /** A town whose stock of a good is far below what it should have. */
    TOWN_SHORTAGE,

    /** A town with destroyed buildings that asks for the material to rebuild them. */
    TOWN_DAMAGE,

    /** News a town has heard and a town nearby has not. The subject is the town that has not. */
    NEWS,

    /** What a fallen soldier carried, which his family wants back. The subject is the family's town. */
    HEIRLOOM(isLive = false),

    /** A world boss's seal that is cracking now. The subject is the boss. */
    SEAL_CRACKING(endsWithItsCause = true),

    /** A world boss at large, in its lair or freed from its seal. Whoever brings it down ends the race. */
    SLAY_BOSS(isLive = false, endsWithItsCause = true),

    /** A temple whose stock of its god's favoured good runs low. The subject is the temple's town. */
    TEMPLE_NEED,

    /** The fallen idol of a ruined town. The subject is the ruin; the other is the town that keeps its god. */
    IDOL_RESTORE,

    /**
     * A god nobody worships any more, whose last shrine lies fallen. The subject is the god; the others are the
     * shrine, a ruin or a sanctuary, and the temple towns nearest it, nearest first. Everyone works on it together.
     */
    FORGOTTEN_GOD(isLive = false),

    /**
     * An oath of vengeance nobody kept. The subject is who swore it, the other the one they swore it for. Whoever
     * avenges or forgives first settles it for the world.
     */
    VENGEANCE(isLive = false, endsWithItsCause = true),

    /**
     * An old ruling house that died out with no heir. The subject is its last ruler, the other the people it ruled.
     * Guilds race for it: the first one to claim it at its founder's tomb becomes its heir.
     */
    HOUSE_CLAIM(isLive = false, endsWithItsCause = true),

    /**
     * A cult a people hunted, whose faithful still hide. The subject is the cult, the other the people. The first
     * master who decides to shelter or expose them settles it for the world; they finish the quest alone.
     */
    CULT(isLive = false),
  }

  enum class Uniqueness {
    /** One prize in the world. Everyone may try, the first one takes it. */
    UNIQUE,

    /** Many masters fill one counter. */
    SHARED,

    /** Each master does it alone and finishes it alone. The quest goes on for the others. */
    PERSONAL,
  }
}
