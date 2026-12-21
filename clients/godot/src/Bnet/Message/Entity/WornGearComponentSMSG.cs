using Godot;

namespace BestiaBehemothClient.Bnet.Message.Entity
{
  /// <summary>
  /// What an entity visibly wears, sent to everyone who sees it. The owner's full equipment details
  /// arrive separately in <see cref="EquipmentComponentSMSG"/>.
  /// </summary>
  [GlobalClass]
  public partial class WornGearComponentSMSG : EntitySMSG
  {
    [Export] public Godot.Collections.Array<int> ItemIds { get; set; } = [];

    /// <summary>The EquipmentSlot ordinal each of <see cref="ItemIds"/> is worn in, by index.</summary>
    [Export] public Godot.Collections.Array<int> Slots { get; set; } = [];

    /// <summary>The item worn in the light-source slot burns. Decided by the server, which burns it down.</summary>
    [Export] public bool LightLit { get; set; }

    /// <summary>A Luminance enchantment's light in metres, night and day; 0 for none.</summary>
    [Export] public int GlowMetres { get; set; }

    public static WornGearComponentSMSG FromProto(ulong entityId, global::Protocol.WornGearComponentSMSG protoWornGear)
    {
      var wornGear = new WornGearComponentSMSG
      {
        EntityId = entityId, LightLit = protoWornGear.LightLit, GlowMetres = (int)protoWornGear.GlowMetres
      };
      foreach (var item in protoWornGear.Items)
      {
        wornGear.ItemIds.Add((int)item.ItemId);
        wornGear.Slots.Add((int)item.Slot);
      }
      return wornGear;
    }

    public override string ToString()
    {
      return $"WornGearComponentSMSG(EntityId={EntityId}, ItemIds=[{string.Join(", ", ItemIds)}], LightLit={LightLit}, GlowMetres={GlowMetres})";
    }
  }
}
