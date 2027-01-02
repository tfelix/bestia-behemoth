using System.Collections.Generic;
using Godot;

namespace BestiaBehemothClient.Bnet.Message.Entity
{
  /// <summary>Turns a state batch into the entity messages it carries, in the order the server sent them.</summary>
  public static class StateBatchMessages
  {
    public static IEnumerable<EntitySMSG> Unpack(global::Protocol.StateBatchSMSG batch)
    {
      foreach (var update in batch.Updates)
      {
        foreach (var delta in update.Components)
        {
          var msg = FromDelta(update.EntityId, delta);
          if (msg != null)
          {
            yield return msg;
          }
        }

        if (update.Vanish != null)
        {
          yield return VanishEntitySMSG.FromProto(update.EntityId, update.Vanish);
        }
      }
    }

    private static EntitySMSG FromDelta(ulong entityId, global::Protocol.ComponentDelta delta)
    {
      switch (delta.ComponentCase)
      {
        case global::Protocol.ComponentDelta.ComponentOneofCase.Position: return PositionComponent.FromProto(entityId, delta.Position);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Path: return PathComponentSMSG.FromProto(entityId, delta.Path);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Health: return HealthComponentSMSG.FromProto(entityId, delta.Health);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Animation: return AnimationComponentSMSG.FromProto(entityId, delta.Animation);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Fx: return EntityFxComponentSMSG.FromProto(entityId, delta.Fx);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Speed: return SpeedComponentSMSG.FromProto(entityId, delta.Speed);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Mana: return ManaComponentSMSG.FromProto(entityId, delta.Mana);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Casting: return CastingComponentSMSG.FromProto(entityId, delta.Casting);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Dead: return DeadComponentSMSG.FromProto(entityId, delta.Dead);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Visual: return VisualComponentSMSG.FromProto(entityId, delta.Visual);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Effects: return BuffListSMSG.FromProto(entityId, delta.Effects);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Stamina: return StaminaComponentSMSG.FromProto(entityId, delta.Stamina);
        case global::Protocol.ComponentDelta.ComponentOneofCase.MasterVisual: return MasterVisualComponentSMSG.FromProto(entityId, delta.MasterVisual);
        case global::Protocol.ComponentDelta.ComponentOneofCase.TownsfolkVisual: return TownsfolkVisualComponentSMSG.FromProto(entityId, delta.TownsfolkVisual);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Level: return LevelComponentSMSG.FromBnet(entityId, delta.Level);
        case global::Protocol.ComponentDelta.ComponentOneofCase.AreaName: return AreaNameComponentSMSG.FromProto(entityId, delta.AreaName);
        case global::Protocol.ComponentDelta.ComponentOneofCase.BlackboardOffer: return BlackboardOfferComponentSMSG.FromProto(entityId, delta.BlackboardOffer);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Exp: return ExpComponentSMSG.FromBnet(entityId, delta.Exp);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Inventory: return InventoryComponentSMSG.FromProto(entityId, delta.Inventory);
        case global::Protocol.ComponentDelta.ComponentOneofCase.SkillPoints: return SkillPointsComponentSMSG.FromProto(entityId, delta.SkillPoints);
        case global::Protocol.ComponentDelta.ComponentOneofCase.SkillList: return SkillListSMSG.FromProto(entityId, delta.SkillList);
        case global::Protocol.ComponentDelta.ComponentOneofCase.LogoutIntent: return LogoutIntentComponentSMSG.FromProto(entityId, delta.LogoutIntent);
        case global::Protocol.ComponentDelta.ComponentOneofCase.CarryCapacity: return CarryCapacityComponentSMSG.FromProto(entityId, delta.CarryCapacity);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Equipment: return EquipmentComponentSMSG.FromProto(entityId, delta.Equipment);
        case global::Protocol.ComponentDelta.ComponentOneofCase.StatusValues: return StatusValuesComponentSMSG.FromProto(entityId, delta.StatusValues);
        case global::Protocol.ComponentDelta.ComponentOneofCase.StatusPoints: return StatusPointsComponentSMSG.FromProto(entityId, delta.StatusPoints);
        case global::Protocol.ComponentDelta.ComponentOneofCase.BaseStatusValues: return BaseStatusValuesComponentSMSG.FromProto(entityId, delta.BaseStatusValues);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Place: return PlaceComponentSMSG.FromProto(entityId, delta.Place);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Construction: return ConstructionComponentSMSG.FromProto(entityId, delta.Construction);
        case global::Protocol.ComponentDelta.ComponentOneofCase.CombatStats: return CombatStatsComponentSMSG.FromProto(entityId, delta.CombatStats);
        case global::Protocol.ComponentDelta.ComponentOneofCase.WornGear: return WornGearComponentSMSG.FromProto(entityId, delta.WornGear);
        case global::Protocol.ComponentDelta.ComponentOneofCase.GuildMemberBeacon: return GuildMemberBeaconComponentSMSG.FromProto(entityId, delta.GuildMemberBeacon);
        case global::Protocol.ComponentDelta.ComponentOneofCase.PartyMemberBeacon: return PartyMemberBeaconComponentSMSG.FromProto(entityId, delta.PartyMemberBeacon);
        case global::Protocol.ComponentDelta.ComponentOneofCase.GuildTag: return GuildTagComponentSMSG.FromProto(entityId, delta.GuildTag);
        case global::Protocol.ComponentDelta.ComponentOneofCase.FactionBadge: return FactionBadgeComponentSMSG.FromProto(entityId, delta.FactionBadge);
        case global::Protocol.ComponentDelta.ComponentOneofCase.BestiaTag: return BestiaTagComponentSMSG.FromProto(entityId, delta.BestiaTag);
        case global::Protocol.ComponentDelta.ComponentOneofCase.LootClaim: return LootClaimComponentSMSG.FromProto(entityId, delta.LootClaim);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Journey: return JourneyComponentSMSG.FromProto(entityId, delta.Journey);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Honor: return HonorComponentSMSG.FromProto(entityId, delta.Honor);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Detecting: return DetectingComponentSMSG.FromProto(entityId, delta.Detecting);
        case global::Protocol.ComponentDelta.ComponentOneofCase.MarkedPrey: return MarkedPreyComponentSMSG.FromProto(entityId, delta.MarkedPrey);
        case global::Protocol.ComponentDelta.ComponentOneofCase.ItemEnchantments: return ItemEnchantmentsComponentSMSG.FromProto(entityId, delta.ItemEnchantments);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Builder: return BuilderComponentSMSG.FromProto(entityId, delta.Builder);
        case global::Protocol.ComponentDelta.ComponentOneofCase.StationWork: return StationWorkComponentSMSG.FromProto(entityId, delta.StationWork);
        case global::Protocol.ComponentDelta.ComponentOneofCase.Fishing: return FishingComponentSMSG.FromProto(entityId, delta.Fishing);
        case global::Protocol.ComponentDelta.ComponentOneofCase.WarpMarks: return WarpMarksComponentSMSG.FromProto(entityId, delta.WarpMarks);
        default:
          GD.PrintErr($"StateBatchMessages: component '{delta.ComponentCase}' of entity {entityId} was not handled!");
          return null;
      }
    }
  }
}
