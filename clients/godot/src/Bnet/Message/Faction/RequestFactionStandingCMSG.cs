using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Faction
{
  /// <summary>The Order window asks how its master and the three Orders stand; answered with a <see cref="FactionStandingSMSG"/>.</summary>
  [Godot.GlobalClass]
  public partial class RequestFactionStandingCMSG : ICMSG
  {
    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        RequestFactionStanding = new global::Protocol.RequestFactionStandingCMSG()
      };
    }
  }
}
