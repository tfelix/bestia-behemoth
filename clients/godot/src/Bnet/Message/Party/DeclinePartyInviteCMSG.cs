using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Party
{
  /// <summary>Declines a party invitation from a <see cref="PartyInvitationSMSG"/>.</summary>
  [Godot.GlobalClass]
  public partial class DeclinePartyInviteCMSG : ICMSG
  {
    public ulong InvitationId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        DeclinePartyInvite = new global::Protocol.DeclinePartyInviteCMSG
        {
          InvitationId = InvitationId
        }
      };
    }
  }
}
