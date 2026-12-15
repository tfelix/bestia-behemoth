using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Party
{
  /// <summary>Leaves the party; when the owner leaves, the party is disbanded.</summary>
  [Godot.GlobalClass]
  public partial class LeavePartyCMSG : ICMSG
  {
    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        LeaveParty = new global::Protocol.LeavePartyCMSG()
      };
    }
  }
}
