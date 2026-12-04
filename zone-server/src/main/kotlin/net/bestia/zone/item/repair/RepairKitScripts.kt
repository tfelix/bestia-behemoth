package net.bestia.zone.item.repair

import net.bestia.zone.item.ecs.ItemTemplateRegistry
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** One [RepairKitScript] per [RepairKit], since an item script answers for a single item. */
@Configuration
class RepairKitScripts {

  @Bean
  fun weaponRepairKitScript(
    templates: ItemTemplateRegistry,
    mender: GearMender,
  ): RepairKitScript {
    return RepairKitScript(RepairKit.WEAPON, templates, mender)
  }

  @Bean
  fun armorRepairKitScript(
    templates: ItemTemplateRegistry,
    mender: GearMender,
  ): RepairKitScript {
    return RepairKitScript(RepairKit.ARMOR, templates, mender)
  }
}
