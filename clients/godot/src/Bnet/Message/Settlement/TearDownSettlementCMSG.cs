using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Settlement
{
  [Godot.GlobalClass]
  public partial class TearDownSettlementCMSG : ICMSG
  {
    public ulong SignEntityId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        TearDownSettlement = new global::Protocol.TearDownSettlementCMSG { SignEntityId = SignEntityId }
      };
    }
  }
}
