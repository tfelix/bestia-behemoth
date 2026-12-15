package net.bestia.zone.breeding

import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.prop.device.DeviceInteraction
import net.bestia.zone.prop.device.DeviceService
import net.bestia.zone.session.ConnectionInfoService
import org.springframework.stereotype.Component

/** Clicking an Incubator opens the shared device window on it, for its owner's master. */
@Component
class IncubatorInteraction(
  connections: ConnectionInfoService,
  devices: DeviceService,
) : DeviceInteraction(connections, devices) {

  override val kind = StaticEntityKind.INCUBATOR
}
