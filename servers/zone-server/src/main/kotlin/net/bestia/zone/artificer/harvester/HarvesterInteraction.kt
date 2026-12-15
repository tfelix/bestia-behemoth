package net.bestia.zone.artificer.harvester

import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.prop.device.DeviceInteraction
import net.bestia.zone.prop.device.DeviceService
import net.bestia.zone.session.ConnectionInfoService
import org.springframework.stereotype.Component

/** Clicking a Mana Harvester opens the device window on it, for its owner. */
@Component
class HarvesterInteraction(
  connections: ConnectionInfoService,
  devices: DeviceService,
) : DeviceInteraction(connections, devices) {

  override val kind = StaticEntityKind.MANA_HARVESTER
}
