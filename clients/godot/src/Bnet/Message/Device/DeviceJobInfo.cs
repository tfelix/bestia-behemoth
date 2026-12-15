using Godot;

namespace BestiaBehemothClient.Bnet.Message.Device
{
  /// <summary>What a device works on right now; the window draws the progress on from these numbers.</summary>
  [GlobalClass]
  public partial class DeviceJobInfo : GodotObject
  {
    /// <summary>What the job makes, or 0 when the device does not say.</summary>
    [Export] public uint ItemId { get; set; }

    [Export] public uint DoneMillis { get; set; }
    [Export] public uint TotalMillis { get; set; }
  }
}
