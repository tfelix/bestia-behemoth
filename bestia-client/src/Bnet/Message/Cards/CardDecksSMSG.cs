using System.Collections.Generic;
using Godot;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>The master's card decks and the cards it owns, sent when asked and after every change.</summary>
  [GlobalClass]
  public partial class CardDecksSMSG : ISMSG
  {
    [Export] public Godot.Collections.Array<CardDeck> Decks { get; set; } = [];

    /// <summary>Copies the master may build with, by rules card id.</summary>
    [Export] public Godot.Collections.Dictionary<int, int> Owned { get; set; } = [];

    [Export] public int MaxDecks { get; set; }

    public static CardDecksSMSG FromProto(global::Bnet.CardDecksSMSG proto)
    {
      var msg = new CardDecksSMSG { Owned = CopiesOf(proto.Owned), MaxDecks = (int)proto.MaxDecks };
      foreach (var deck in proto.Decks)
      {
        msg.Decks.Add(CardDeck.FromProto(deck));
      }

      return msg;
    }

    internal static Godot.Collections.Dictionary<int, int> CopiesOf(IEnumerable<global::Bnet.CardCopies> copies)
    {
      var byCard = new Godot.Collections.Dictionary<int, int>();
      foreach (var entry in copies)
      {
        byCard[(int)entry.CardRulesId] = (int)entry.Copies;
      }

      return byCard;
    }
  }
}
