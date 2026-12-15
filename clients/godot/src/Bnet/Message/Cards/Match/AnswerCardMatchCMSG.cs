using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>Accepts a challenge with one of the own decks, or declines it.</summary>
  [Godot.GlobalClass]
  public partial class AnswerCardMatchCMSG : ICMSG
  {
    public long MatchId { get; set; }
    public bool Accept { get; set; }

    /// <summary>Only read on an accept.</summary>
    public long DeckId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        AnswerCardMatch = new global::Protocol.AnswerCardMatchCMSG { MatchId = (ulong)MatchId, Accept = Accept, DeckId = (ulong)DeckId },
      };
    }
  }
}
