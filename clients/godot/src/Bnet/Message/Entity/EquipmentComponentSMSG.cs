using Protocol;
using Godot;

namespace BestiaBehemothClient.Bnet.Message.Entity
{
  /// <summary>
  /// Equipment component message from server: what an entity currently wears, one entry per
  /// occupied slot. Carries no "available slots" mask - that is static content the client reads
  /// from its own bestia DB.
  /// </summary>
  [GlobalClass]
  public partial class EquipmentComponentSMSG : EntitySMSG
  {
    [Export] public Godot.Collections.Array<EquippedItem> Items { get; set; } = [];

    /// <summary>
    /// Ammo item ids in the order they are shot. Pointers at the bag: count each from the inventory.
    /// </summary>
    [Export] public Godot.Collections.Array<long> QuiverItemIds { get; set; } = [];

    public EquipmentComponentSMSG()
    {
    }

    /// <summary>
    /// Static factory method to create EquipmentComponentSMSG from protobuf message
    /// </summary>
    /// <param name="protoEquipment">The protobuf EquipmentComponentSMSG message from the server</param>
    /// <returns>A new EquipmentComponentSMSG instance</returns>
    public static EquipmentComponentSMSG FromProto(ulong entityId, global::Protocol.EquipmentComponentSMSG protoEquipment)
    {
      var equipment = new EquipmentComponentSMSG()
      {
        EntityId = entityId
      };

      foreach (var protoItem in protoEquipment.Items)
      {
        equipment.Items.Add(EquippedItem.FromProto(protoItem));
      }

      foreach (var itemId in protoEquipment.QuiverItemIds)
      {
        equipment.QuiverItemIds.Add(itemId);
      }

      return equipment;
    }

    public override string ToString()
    {
      return $"EquipmentComponentSMSG(EntityId={EntityId}, ItemCount={Items.Count})";
    }
  }
}
