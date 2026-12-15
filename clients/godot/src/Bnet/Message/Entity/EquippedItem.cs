using Godot;

namespace BestiaBehemothClient.Bnet.Message.Entity
{
  /// <summary>
  /// Represents a single worn item. Slot is an EquipmentSlot ordinal.
  /// </summary>
  [GlobalClass]
  public partial class EquippedItem : RefCounted
  {
    [Export] public uint Slot { get; set; }
    [Export] public uint ItemId { get; set; }
    [Export] public ulong UniqueId { get; set; }

    /// <summary>
    /// Wear on the backing item instance. Both zero for a plain stack and for gear with no durability
    /// at all, so a wear bar is drawn only when <see cref="MaxDurability"/> is greater than zero.
    /// </summary>
    [Export] public uint Durability { get; set; }
    [Export] public uint MaxDurability { get; set; }

    /// <summary>
    /// Sockets of the backing instance, opened at the forge or by Item Customization. Nothing can fill one yet.
    /// </summary>
    [Export] public uint Slots { get; set; }

    /// <summary>
    /// Upgrades on the backing instance, the same number the inventory draws as a +N suffix. Carried here so
    /// taking a piece off does not change what it says it is.
    /// </summary>
    [Export] public uint UpgradeLevel { get; set; }

    /// <summary>
    /// This copy's item level: its base level raised by its stats and sockets, without the upgrade level.
    /// </summary>
    [Export] public uint ItemLevel { get; set; }

    /// <summary>
    /// What this copy rolled when it was made. Fixed stats are static item data and not sent.
    /// </summary>
    [Export] public Godot.Collections.Array<ItemStatValue> RolledStats { get; set; } = [];

    /// <summary>What fills the sockets, in order.</summary>
    [Export] public Godot.Collections.Array<ItemEssence> Essences { get; set; } = [];

    /// <summary>The spells bound to this copy.</summary>
    [Export] public Godot.Collections.Array<HeldItemEnchantment> Enchantments { get; set; } = [];

    /// <summary>Who crafted this copy and in which world; both empty for an item nobody crafted.</summary>
    [Export] public string CraftedBy { get; set; } = "";
    [Export] public string CraftedIn { get; set; } = "";

    public static EquippedItem FromProto(global::Protocol.EquippedItem protoItem)
    {
      return new EquippedItem
      {
        Slot = protoItem.Slot,
        ItemId = protoItem.ItemId,
        UniqueId = protoItem.UniqueId,
        Durability = protoItem.Durability,
        MaxDurability = protoItem.MaxDurability,
        Slots = protoItem.Slots,
        UpgradeLevel = protoItem.UpgradeLevel,
        ItemLevel = protoItem.ItemLevel,
        RolledStats = ItemStatValue.FromProto(protoItem.RolledStats),
        Essences = ItemEssence.FromProto(protoItem.Essences),
        Enchantments = HeldItemEnchantment.FromProto(protoItem.Enchantments),
        CraftedBy = protoItem.CraftedBy,
        CraftedIn = protoItem.CraftedIn
      };
    }
  }
}
