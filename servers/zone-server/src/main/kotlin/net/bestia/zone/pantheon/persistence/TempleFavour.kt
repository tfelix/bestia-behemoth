package net.bestia.zone.pantheon.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import net.bestia.zone.pantheon.BlessingTheme
import java.time.Instant

/** A god's favour for a master, which lasts until [lastsUntil] in real time, played or not. */
@Entity
@Table(name = "temple_favour", uniqueConstraints = [UniqueConstraint(columnNames = ["master_id", "theme"])])
class TempleFavour(
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  var id: Long = 0,

  @Column(name = "master_id", nullable = false)
  var masterId: Long = 0,

  @Enumerated(EnumType.STRING)
  @Column(name = "theme", nullable = false, length = 16)
  var theme: BlessingTheme = BlessingTheme.VALOR,

  @Column(name = "lasts_until", nullable = false)
  var lastsUntil: Instant = Instant.EPOCH,
)
