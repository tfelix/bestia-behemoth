package net.bestia.zone.recap

import net.bestia.zone.recap.persistence.MasterSurveyRepository
import net.bestia.zone.world.WorldScopedData
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

@Component
@Order(1)
class MasterSurveyWipe(private val surveys: MasterSurveyRepository) : WorldScopedData {

  override fun wipe() {
    surveys.deleteAll()
  }
}
