using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Party
{
  /// <summary>The party owner removes a member from their own party.</summary>
  [Godot.GlobalClass]
  public partial class RemovePartyMemberCMSG : ICMSG
  {
    public ulong MemberMasterId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        RemovePartyMember = new global::Protocol.RemovePartyMemberCMSG
        {
          MemberMasterId = MemberMasterId
        }
      };
    }
  }
}
