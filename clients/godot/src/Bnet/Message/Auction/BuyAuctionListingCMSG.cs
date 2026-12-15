using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Auction
{
  /// <summary>Buys a whole listing at its price.</summary>
  [Godot.GlobalClass]
  public partial class BuyAuctionListingCMSG : ICMSG
  {
    public ulong HouseEntityId { get; set; }

    public ulong ListingId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        BuyAuctionListing = new global::Protocol.BuyAuctionListingCMSG
        {
          HouseEntityId = HouseEntityId,
          ListingId = ListingId
        }
      };
    }
  }
}
