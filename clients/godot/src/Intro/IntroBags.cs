using System.Collections.Generic;
using System.Linq;
using Protocol;

namespace BestiaBehemothClient.Intro
{
  /// <summary>One item of the intro, as the zone would hold a player item.</summary>
  public sealed record IntroItem(uint ItemId, ulong PlayerItemId, ulong UniqueId, uint Weight, uint MaxDurability = 0,
    uint? EquipSlot = null)
  {
    public bool Equipped { get; set; }

    /// <summary>More than one for a stack: logs pile up as one item, as they do in the zone.</summary>
    public uint Amount { get; set; } = 1;
  }

  /// <summary>
  /// What the master carries and wears, and what lies in the house's chest. Moves items between them by the rules
  /// the zone applies, and writes them as the components the client shows.
  /// </summary>
  public sealed class IntroBags
  {
    /// <summary>zone-server's <c>EquipmentSlot</c> ordinals.</summary>
    public const uint ArmorSlot = 2;
    public const uint RightHandSlot = 5;

    /// <summary>Room for the gear and a few logs, which weigh nine kilos each.</summary>
    public const uint CarryLimit = 6000;

    /// <summary>items.yml: an apple, a stone hatchet and a leather jerkin. Templates: each bag holds its own copy.</summary>
    public static readonly IntroItem Apple = new(1, 101, 0, 15);
    public static readonly IntroItem StoneHatchet = new(120, 102, 1002, 180, 60, RightHandSlot);
    public static readonly IntroItem LeatherJerkin = new(164, 103, 1003, 150, 160, ArmorSlot);
    public static readonly IntroItem Log = new(59, 104, 0, 900);

    /// <summary>Dörthe's note: a parchment, read as it is picked up.</summary>
    public static readonly IntroItem Note = new(234, 105, 0, 3);

    private readonly List<IntroItem> _master = new();
    private readonly List<IntroItem> _chest = new() { StoneHatchet with { }, LeatherJerkin with { } };

    public bool ChestIsEmpty => _chest.Count == 0;

    public bool MasterHolds(IntroItem item) => _master.Any(i => i.PlayerItemId == item.PlayerItemId);

    public bool MasterWears(IntroItem item) => _master.Any(i => i.PlayerItemId == item.PlayerItemId && i.Equipped);

    public void GiveMaster(IntroItem item)
    {
      var held = _master.FirstOrDefault(i => i.PlayerItemId == item.PlayerItemId);
      if (held != null)
      {
        held.Amount += item.Amount;
        return;
      }

      _master.Add(item with { });
    }

    public uint MasterCount(IntroItem item) =>
      _master.FirstOrDefault(i => i.PlayerItemId == item.PlayerItemId)?.Amount ?? 0;

    public bool TakeFromMaster(ulong playerItemId) => _master.RemoveAll(i => i.PlayerItemId == playerItemId && !i.Equipped) > 0;

    /// <summary>Moves an item from the chest to the master or back; false if it is not where the move starts.</summary>
    public bool Transfer(bool toMaster, ulong playerItemId)
    {
      var (from, to) = toMaster ? (_chest, _master) : (_master, _chest);
      var item = from.FirstOrDefault(i => i.PlayerItemId == playerItemId && !i.Equipped);
      if (item == null)
      {
        return false;
      }

      from.Remove(item);
      to.Add(item);
      return true;
    }

    /// <summary>Puts on a carried item in its own slot, taking off what was worn there; false if it does not fit.</summary>
    public bool Equip(ulong playerItemId, uint slot)
    {
      var item = _master.FirstOrDefault(i => i.PlayerItemId == playerItemId);
      if (item == null || item.EquipSlot != slot)
      {
        return false;
      }

      Unequip(slot);
      item.Equipped = true;
      return true;
    }

    public bool Unequip(uint slot)
    {
      var worn = _master.FirstOrDefault(i => i.Equipped && i.EquipSlot == slot);
      if (worn == null)
      {
        return false;
      }

      worn.Equipped = false;
      return true;
    }

    public InventoryComponentSMSG MasterInventory() => InventoryOf(_master);

    public InventoryComponentSMSG ChestInventory() => InventoryOf(_chest);

    public EquipmentComponentSMSG Equipment()
    {
      var equipment = new EquipmentComponentSMSG();
      equipment.Items.Add(Worn().Select(i => new EquippedItem
      {
        Slot = i.EquipSlot!.Value,
        ItemId = i.ItemId,
        UniqueId = i.UniqueId,
        Durability = i.MaxDurability,
        MaxDurability = i.MaxDurability
      }));
      return equipment;
    }

    public WornGearComponentSMSG WornGear()
    {
      var gear = new WornGearComponentSMSG();
      gear.Items.Add(Worn().Select(i => new WornItem { Slot = i.EquipSlot!.Value, ItemId = i.ItemId }));
      return gear;
    }

    public CarryCapacityComponentSMSG CarryCapacity() => new()
    {
      Current = (uint)_master.Sum(i => i.Weight * i.Amount),
      Max = CarryLimit
    };

    private IEnumerable<IntroItem> Worn() => _master.Where(i => i.Equipped);

    private static InventoryComponentSMSG InventoryOf(IEnumerable<IntroItem> items)
    {
      var inventory = new InventoryComponentSMSG();
      inventory.Items.Add(items.Select(i => new InventoryItem
      {
        ItemId = i.ItemId,
        PlayerItemId = i.PlayerItemId,
        UniqueId = i.UniqueId,
        Amount = i.Amount,
        Equipped = i.Equipped,
        Durability = i.MaxDurability,
        MaxDurability = i.MaxDurability,
        Weight = i.Weight
      }));
      return inventory;
    }
  }
}
