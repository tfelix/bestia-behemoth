using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Guild
{
  /// <summary>Lets an expelled master be invited into the guild again.</summary>
  [Godot.GlobalClass]
  public partial class LiftGuildExpulsionCMSG : ICMSG
  {
    public ulong MasterId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        LiftGuildExpulsion = new global::Protocol.LiftGuildExpulsionCMSG
        {
          MasterId = MasterId
        }
      };
    }
  }
}
