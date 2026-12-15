using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Auction
{
  /// <summary>Asks for the Won &amp; Bought window: everything waiting at linked houses.</summary>
  [Godot.GlobalClass]
  public partial class RequestPickupsCMSG : ICMSG
  {
    public override Envelope ToEnvelope()
    {
      return new Envelope { RequestPickups = new global::Protocol.RequestPickupsCMSG() };
    }
  }
}
