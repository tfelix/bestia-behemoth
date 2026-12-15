using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Auction
{
  /// <summary>The owner ends a Trade Agreement at one of their houses.</summary>
  [Godot.GlobalClass]
  public partial class CutTradeLinkCMSG : ICMSG
  {
    public ulong HouseEntityId { get; set; }

    public ulong PartnerMasterId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        CutTradeLink = new global::Protocol.CutTradeLinkCMSG
        {
          HouseEntityId = HouseEntityId,
          PartnerMasterId = PartnerMasterId
        }
      };
    }
  }
}
