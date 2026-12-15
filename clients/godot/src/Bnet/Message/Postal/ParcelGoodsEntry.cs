using BestiaBehemothClient.Bnet.Message.Entity;
using Godot;

namespace BestiaBehemothClient.Bnet.Message.Postal
{
  /// <summary>One pile or copy in a parcel, with the copy's own state for its tooltip.</summary>
  /// <remarks>Its own file because Godot registers one <c>[GlobalClass]</c> per C# file, see <c>ShopEntry</c>.</remarks>
  [GlobalClass]
  public partial class ParcelGoodsEntry : GodotObject
  {
    /// <summary>Names this line when only it is collected.</summary>
    [Export] public ulong SlotId { get; set; }
    [Export] public ulong ItemId { get; set; }
    [Export] public int Amount { get; set; }
    [Export] public int ItemLevel { get; set; }
    [Export] public int UpgradeLevel { get; set; }
    [Export] public int Durability { get; set; }
    [Export] public int MaxDurability { get; set; }
    [Export] public int Slots { get; set; }
    [Export] public Godot.Collections.Array<ItemStatValue> RolledStats { get; set; } = [];

    /// <summary>What fills the sockets, in order.</summary>
    [Export] public Godot.Collections.Array<ItemEssence> Essences { get; set; } = [];

    /// <summary>What an essence gem holds; null on every other item.</summary>
    [Export] public ItemEssence HeldEssence { get; set; }

    public static ParcelGoodsEntry FromProto(global::Protocol.ParcelGoods proto)
    {
      return new ParcelGoodsEntry
      {
        SlotId = proto.SlotId,
        ItemId = proto.ItemId,
        Amount = proto.Amount,
        ItemLevel = proto.ItemLevel,
        UpgradeLevel = proto.UpgradeLevel,
        Durability = proto.Durability,
        MaxDurability = proto.MaxDurability,
        Slots = proto.Slots,
        RolledStats = ItemStatValue.FromProto(proto.RolledStats),
        Essences = ItemEssence.FromProto(proto.Essences),
        HeldEssence = ItemEssence.FromProto(proto.HeldEssence)
      };
    }
  }
}
