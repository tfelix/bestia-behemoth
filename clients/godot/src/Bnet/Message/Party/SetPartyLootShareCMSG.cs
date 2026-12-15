using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Party
{
  /// <summary>The party owner picks how the party holds its drops; every member is sent the new roster.</summary>
  [Godot.GlobalClass]
  public partial class SetPartyLootShareCMSG : ICMSG
  {
    /// <summary>True for Take turns, false for Party share.</summary>
    public bool TakeTurns { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        SetPartyLootShare = new global::Protocol.SetPartyLootShareCMSG
        {
          LootShare = TakeTurns ? PartyLootShare.TakeTurns : PartyLootShare.PartyShare
        }
      };
    }
  }
}
