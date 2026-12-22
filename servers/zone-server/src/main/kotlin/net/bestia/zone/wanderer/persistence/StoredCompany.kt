package net.bestia.zone.wanderer.persistence

import net.bestia.zone.navigation.route.GroundRoute
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.Version

/** Where a wandering company is and what it does. Its position between two towns follows from the time alone. */
@Entity
@Table(name = "wandering_company")
class StoredCompany(
  @Id
  @Column(name = "company_id", nullable = false, length = 64)
  var companyId: String = "",

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  var phase: Phase = Phase.STAYING,

  /** The agenda entry it is at or on its way to. */
  @Column(name = "stop_index", nullable = false)
  var stopIndex: Int = 0,

  /** The town it is in or heading for; null where a game master called it to a spot outside one. */
  @Column
  var settlement: Int? = null,

  /** Voxels of the place it is at or heading for. */
  @Column(nullable = false)
  var x: Long = 0,

  @Column(nullable = false)
  var y: Long = 0,

  /** Bestia second it arrived here, or set out. */
  @Column(name = "since_second", nullable = false)
  var sinceSecond: Long = 0,

  /** Bestia second it moves on, or arrives. */
  @Column(name = "until_second", nullable = false)
  var untilSecond: Long = 0,

  /** The way it walks while [Phase.TRAVELLING], as `GroundRoute.encode` writes it; empty otherwise. */
  @Column(columnDefinition = "MEDIUMTEXT", nullable = false)
  var route: String = "",

  /** Bestia second a game master stopped it, null while it goes on. */
  @Column(name = "paused_at_second")
  var pausedAtSecond: Long? = null,

  /** The `StoredDate` it is at or heading for. */
  @Column(name = "date_id")
  var dateId: Long? = null,

  /** The towns it was in last, newest first, comma separated. */
  @Column(nullable = false, length = 255)
  var visited: String = "",

  /** The character whose death broke the company up. */
  @Column(name = "lost_member", length = 64)
  var lostMember: String? = null,
) {

  /** A company changes on the planner, a game master's word and a death, on any node. The later one must not win silently. */
  @Version
  @Column(nullable = false)
  var version: Long? = null

  enum class Phase {
    STAYING,
    TRAVELLING,

    /** Sent away by a game master, who can bring it back. */
    AWAY,

    /** A member was killed. Final in this world. */
    BROKEN_UP,
  }
}
