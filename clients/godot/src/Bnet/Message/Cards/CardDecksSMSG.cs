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

    /// <summary>The master's card match rating and record.</summary>
    [Export] public int Rating { get; set; }

    [Export] public int Wins { get; set; }
    [Export] public int Losses { get; set; }
    [Export] public int Draws { get; set; }

    public static CardDecksSMSG FromProto(global::Protocol.CardDecksSMSG proto)
    {
      var msg = new CardDecksSMSG
      {
        Owned = CopiesOf(proto.Owned),
        MaxDecks = (int)proto.MaxDecks,
        Rating = (int)(proto.Standing?.Rating ?? 0),
        Wins = (int)(proto.Standing?.Wins ?? 0),
        Losses = (int)(proto.Standing?.Losses ?? 0),
        Draws = (int)(proto.Standing?.Draws ?? 0),
      };
      foreach (var deck in proto.Decks)
      {
        msg.Decks.Add(CardDeck.FromProto(deck));
      }

      return msg;
    }

    internal static Godot.Collections.Dictionary<int, int> CopiesOf(IEnumerable<global::Protocol.CardCopies> copies)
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
