using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Guild
{
  /// <summary>Asks for this player's guild; answered with a <see cref="GuildInfoSMSG"/>.</summary>
  [Godot.GlobalClass]
  public partial class RequestGuildInfoCMSG : ICMSG
  {
    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        RequestGuildInfo = new global::Protocol.RequestGuildInfoCMSG()
      };
    }
  }
}
