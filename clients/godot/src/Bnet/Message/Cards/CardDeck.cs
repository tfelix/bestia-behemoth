using Godot;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>One saved deck, with whether the rules allow it and whether the master owns its cards.</summary>
  [GlobalClass]
  public partial class CardDeck : GodotObject
  {
    [Export] public long DeckId { get; set; }
    [Export] public string Name { get; set; } = "";

    /// <summary>Copies by rules card id.</summary>
    [Export] public Godot.Collections.Dictionary<int, int> Cards { get; set; } = [];

    [Export] public bool Legal { get; set; }
    [Export] public bool Owned { get; set; }
    [Export] public Godot.Collections.Array<CardDeckProblem> Problems { get; set; } = [];

    public static CardDeck FromProto(global::Protocol.CardDecksSMSG.Types.Deck proto)
    {
      var deck = new CardDeck
      {
        DeckId = (long)proto.DeckId,
        Name = proto.Name,
        Cards = CardDecksSMSG.CopiesOf(proto.Cards),
        Legal = proto.Legal,
        Owned = proto.Owned,
      };
      foreach (var problem in proto.Problems)
      {
        deck.Problems.Add(CardDeckProblem.FromProto(problem));
      }

      return deck;
    }
  }
}
