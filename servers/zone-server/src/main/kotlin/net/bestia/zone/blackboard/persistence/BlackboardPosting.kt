package net.bestia.zone.blackboard.persistence

import jakarta.persistence.Column
import jakarta.persistence.CascadeType
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToOne
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import net.bestia.zone.blackboard.CommissionKind
import net.bestia.zone.item.persistence.ItemContainer
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.Instant

/**
 * The money behind one blackboard quest. The pay was taken from the poster's bag when it was posted and is held
 * here as a number, like an auction bid; deliverers are paid from [payLeft], and what is left goes back by post.
 * An assigned commission also holds the [collateral] of the master who took it on.
 */
@Entity
@Table(
  name = "blackboard_posting",
  uniqueConstraints = [UniqueConstraint(columnNames = ["quest_id"])],
  indexes = [Index(columnList = "poster_master_id")]
)
class BlackboardPosting(
  @Column(name = "quest_id", nullable = false)
  val questId: Long,

  @Column(name = "poster_master_id", nullable = false)
  val posterMasterId: Long,

  @Column(name = "coins_each", nullable = false)
  val coinsEach: Long,

  @Column(name = "pay_left", nullable = false)
  var payLeft: Long,

  @Column(name = "fee_paid", nullable = false)
  val feePaid: Long,

  /** The end of the board time, and once an assigned commission is taken, the end of its job. */
  @Column(nullable = false)
  var deadline: Instant,

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(nullable = false)
  val kind: CommissionKind = CommissionKind.GATHER,

  /** What taking an assigned commission on costs. Held here from then on. */
  @Column(nullable = false)
  val collateral: Long = 0,

  /** A Transport: the town its goods were packed in, where they are picked up. */
  @Column(name = "origin_settlement")
  val originSettlement: Int? = null,

  /** A Transport: the town its goods go to. */
  @Column(name = "destination_settlement")
  val destinationSettlement: Int? = null,

  /** A Transport: the item level of its goods, which the crate is stolen at. */
  @Column(name = "cargo_level", nullable = false)
  val cargoLevel: Int = 0,

  /** A Transport: the goods, out of everybody's bag while they are on the road. */
  @OneToOne(cascade = [CascadeType.ALL], orphanRemoval = true)
  @JoinColumn(name = "cargo_container_id")
  val cargo: ItemContainer? = null,
) {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  val id: Long = 0

  /** When a withdrawn quest stops taking hand-ins. */
  @Column(name = "closes_at")
  var closesAt: Instant? = null

  /** Who took an assigned commission on. */
  @Column(name = "accepter_master_id")
  var accepterMasterId: Long? = null

  /** The poster's bestia that posted it, such as one that hires a guard for its own trip; null when the master did. */
  @Column(name = "poster_bestia_id")
  var posterBestiaId: Long? = null

  /** The accepter's bestia that took the job on for it; null when the master did. */
  @Column(name = "accepter_bestia_id")
  var accepterBestiaId: Long? = null

  /** The settlement of the board where the accepter signed: it keeps the honor the job earns or costs. */
  @Column(name = "broker_settlement")
  var brokerSettlement: Int? = null

  /** The sealed crate a Transport's accepter carries, once it picked it up. */
  @Column(name = "crate_instance_id")
  var crateInstanceId: Long? = null

  /** Ended and paid out: nothing more moves through this posting. */
  @Column(nullable = false)
  var settled: Boolean = false
}
