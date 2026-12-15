using Protocol;
using Godot;

namespace BestiaBehemothClient.Bnet.Message.Master
{
  /// <summary>
  /// Message for selecting a master to play with on the server
  /// </summary>
  [Godot.GlobalClass]
  public partial class SelectMasterCMSG : ICMSG
  {
    [Export]
    public ulong MasterId { get; set; } = 0;

    public override Envelope ToEnvelope()
    {
      var selectMaster = new global::Protocol.SelectMasterCMSG
      {
        MasterId = MasterId
      };

      return new Envelope
      {
        SelectMaster = selectMaster
      };
    }
  }
}