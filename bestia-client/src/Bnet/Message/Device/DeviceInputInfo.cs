using Godot;

namespace BestiaBehemothClient.Bnet.Message.Device
{
  /// <summary>One slot of a device to load. A pile holds one item at a time; a unique item comes with its instance.</summary>
  [GlobalClass]
  public partial class DeviceInputInfo : GodotObject
  {
    /// <summary>The item ids this slot takes.</summary>
    [Export] public Godot.Collections.Array<uint> Accepts { get; set; } = [];

    /// <summary>0 while the slot is empty.</summary>
    [Export] public uint ItemId { get; set; }

    [Export] public uint Amount { get; set; }
    [Export] public uint Capacity { get; set; }

    /// <summary>The instance of a unique item in the slot, or 0 for a pile.</summary>
    [Export] public ulong UniqueId { get; set; }

    /// <summary>Whether the owner may take it back out.</summary>
    [Export] public bool Takeable { get; set; }

    /// <summary>A Bestia egg in the slot, as its owner reads it; null for anything else.</summary>
    [Export] public BestiaBehemothClient.Bnet.Message.Breeding.BestiaEggInfo Egg { get; set; }
  }
}
