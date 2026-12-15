using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>Challenges the master behind <see cref="TargetEntityId"/> to a card match with one of the own decks.</summary>
  [Godot.GlobalClass]
  public partial class ChallengeCardMatchCMSG : ICMSG
  {
    public long TargetEntityId { get; set; }
    public long DeckId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        ChallengeCardMatch = new global::Protocol.ChallengeCardMatchCMSG { TargetEntityId = (ulong)TargetEntityId, DeckId = (ulong)DeckId },
      };
    }
  }
}
