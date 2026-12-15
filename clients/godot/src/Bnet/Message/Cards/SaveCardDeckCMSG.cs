using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>Saves a deck, maybe as a draft; answered with a <see cref="CardDecksSMSG"/>.</summary>
  [Godot.GlobalClass]
  public partial class SaveCardDeckCMSG : ICMSG
  {
    /// <summary>0 makes a new deck.</summary>
    public long DeckId { get; set; }

    public string Name { get; set; } = "";

    /// <summary>Copies by rules card id.</summary>
    public Godot.Collections.Dictionary<int, int> Cards { get; set; } = [];

    public override Envelope ToEnvelope()
    {
      var save = new global::Protocol.SaveCardDeckCMSG { DeckId = (ulong)DeckId, Name = Name };
      foreach (var (card, copies) in Cards)
      {
        save.Cards.Add(new global::Protocol.CardCopies { CardRulesId = (uint)card, Copies = (uint)copies });
      }

      return new Envelope { SaveCardDeck = save };
    }
  }
}
