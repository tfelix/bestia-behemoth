using Godot;

namespace BestiaBehemothClient.Bnet.Message.Device
{
  /// <summary>One stack waiting in a device's output.</summary>
  [GlobalClass]
  public partial class DeviceStackInfo : GodotObject
  {
    [Export] public uint ItemId { get; set; }
    [Export] public uint Amount { get; set; }
  }
}
