using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>Deletes a deck; answered with a <see cref="CardDecksSMSG"/>.</summary>
  [Godot.GlobalClass]
  public partial class DeleteCardDeckCMSG : ICMSG
  {
    public long DeckId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope { DeleteCardDeck = new global::Protocol.DeleteCardDeckCMSG { DeckId = (ulong)DeckId } };
    }
  }
}
