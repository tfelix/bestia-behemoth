using Godot;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>One reason why the rules do not let a deck be played.</summary>
  [GlobalClass]
  public partial class CardDeckProblem : GodotObject
  {
    public enum ProblemKind
    {
      TooFewCards,
      TooManyCopies,
      UnknownCard,
    }

    [Export] public ProblemKind Kind { get; set; }

    /// <summary>The card a copy problem or an unknown card is about.</summary>
    [Export] public int CardRulesId { get; set; }

    /// <summary>Cards in the deck, or copies of the card.</summary>
    [Export] public int Count { get; set; }

    /// <summary>The fewest cards a deck needs, or the most copies a card may have.</summary>
    [Export] public int Limit { get; set; }

    public static CardDeckProblem FromProto(global::Protocol.CardDecksSMSG.Types.DeckProblem proto)
    {
      return proto.ProblemCase switch
      {
        global::Protocol.CardDecksSMSG.Types.DeckProblem.ProblemOneofCase.TooFewCards => new CardDeckProblem
        {
          Kind = ProblemKind.TooFewCards,
          Count = (int)proto.TooFewCards.Cards,
          Limit = (int)proto.TooFewCards.Min,
        },
        global::Protocol.CardDecksSMSG.Types.DeckProblem.ProblemOneofCase.TooManyCopies => new CardDeckProblem
        {
          Kind = ProblemKind.TooManyCopies,
          CardRulesId = (int)proto.TooManyCopies.CardRulesId,
          Count = (int)proto.TooManyCopies.Copies,
          Limit = (int)proto.TooManyCopies.Max,
        },
        _ => new CardDeckProblem { Kind = ProblemKind.UnknownCard, CardRulesId = (int)proto.UnknownCardRulesId },
      };
    }
  }
}
