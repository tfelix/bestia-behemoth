using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Device
{
  /// <summary>Puts items from the master's bag into one input of their device.</summary>
  [Godot.GlobalClass]
  public partial class DeviceLoadCMSG : ICMSG
  {
    public ulong StructureId { get; set; }
    public uint Input { get; set; }
    public uint ItemId { get; set; }
    public uint Amount { get; set; }

    /// <summary>The instance of a unique item, such as an egg, or 0 for a pile.</summary>
    public ulong UniqueId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        DeviceLoad = new global::Protocol.DeviceLoadCMSG
        {
          StructureId = StructureId, Input = Input, ItemId = ItemId, Amount = Amount, UniqueId = UniqueId
        }
      };
    }
  }
}
