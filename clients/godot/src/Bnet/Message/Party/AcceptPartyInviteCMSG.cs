using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Party
{
  /// <summary>Accepts a party invitation from a <see cref="PartyInvitationSMSG"/>.</summary>
  [Godot.GlobalClass]
  public partial class AcceptPartyInviteCMSG : ICMSG
  {
    public ulong InvitationId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        AcceptPartyInvite = new global::Protocol.AcceptPartyInviteCMSG
        {
          InvitationId = InvitationId
        }
      };
    }
  }
}
