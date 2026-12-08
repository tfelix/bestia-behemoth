package net.bestia.zone.pantheon

import net.bestia.zone.pantheon.persistence.RaisedIdolRepository
import net.bestia.zone.pantheon.persistence.RaisedSanctuaryRepository
import net.bestia.zone.pantheon.persistence.SecondPatronRepository
import net.bestia.zone.pantheon.persistence.TempleDeedRepository
import net.bestia.zone.pantheon.persistence.TempleFavourRepository
import net.bestia.zone.pantheon.persistence.TempleLetterRepository
import net.bestia.zone.pantheon.persistence.TempleStockRepository
import net.bestia.zone.world.WorldScopedData
import org.springframework.stereotype.Component

/** The temples of a world that is being replaced. Holds only repositories: the world service needs it to be built. */
@Component
class TempleWipe(
  private val stocks: TempleStockRepository,
  private val favours: TempleFavourRepository,
  private val raisedIdols: RaisedIdolRepository,
  private val raisedSanctuaries: RaisedSanctuaryRepository,
  private val secondPatrons: SecondPatronRepository,
  private val deeds: TempleDeedRepository,
  private val letters: TempleLetterRepository,
) : WorldScopedData {

  override fun wipe() {
    stocks.deleteAllInBatch()
    favours.deleteAllInBatch()
    raisedIdols.deleteAllInBatch()
    raisedSanctuaries.deleteAllInBatch()
    secondPatrons.deleteAllInBatch()
    deeds.deleteAllInBatch()
    letters.deleteAllInBatch()
  }
}
