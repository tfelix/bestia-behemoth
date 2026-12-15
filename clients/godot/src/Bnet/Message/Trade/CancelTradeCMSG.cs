using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Trade
{
  /// <summary>
  /// Calls the whole trade off.
  /// </summary>
  [Godot.GlobalClass]
  public partial class CancelTradeCMSG : ICMSG
  {
    public ulong TradeId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        CancelTrade = new global::Protocol.CancelTradeCMSG
        {
          TradeId = TradeId
        }
      };
    }
  }
}
