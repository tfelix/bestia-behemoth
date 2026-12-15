using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>Asks for the master's card decks; answered with a <see cref="CardDecksSMSG"/>.</summary>
  [Godot.GlobalClass]
  public partial class GetCardDecksCMSG : ICMSG
  {
    public override Envelope ToEnvelope()
    {
      return new Envelope { GetCardDecks = new global::Protocol.GetCardDecksCMSG() };
    }
  }
}
