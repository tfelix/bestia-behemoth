using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Master
{
  /// <summary>Deletes a preset. Its bestias keep the orders they had, as their own.</summary>
  [Godot.GlobalClass]
  public partial class DeleteOrderPresetCMSG : ICMSG
  {
    public ulong PresetId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope { DeleteOrderPreset = new global::Protocol.DeleteOrderPresetCMSG { PresetId = PresetId } };
    }
  }
}
