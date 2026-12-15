using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Guild
{
  /// <summary>Leaves the guild. The leader cannot leave, only disband.</summary>
  [Godot.GlobalClass]
  public partial class LeaveGuildCMSG : ICMSG
  {
    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        LeaveGuild = new global::Protocol.LeaveGuildCMSG()
      };
    }
  }
}
