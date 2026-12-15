using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Master
{
  /// <summary>Asks for the orders of one of the player's bestias.</summary>
  [Godot.GlobalClass]
  public partial class GetBestiaOrdersCMSG : ICMSG
  {
    public ulong PlayerBestiaId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope { GetBestiaOrders = new global::Protocol.GetBestiaOrdersCMSG { PlayerBestiaId = PlayerBestiaId } };
    }
  }
}
