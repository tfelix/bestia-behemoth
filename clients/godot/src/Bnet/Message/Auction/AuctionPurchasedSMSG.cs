using Godot;

namespace BestiaBehemothClient.Bnet.Message.Auction
{
  /// <summary>A listing this client bought. The goods are already in the inventory.</summary>
  [GlobalClass]
  public partial class AuctionPurchasedSMSG : ISMSG
  {
    [Export] public ulong ListingId { get; set; }
    [Export] public ulong ItemId { get; set; }
    [Export] public int Amount { get; set; }

    /// <summary>The town of the linked house the goods wait at; empty when they were handed over.</summary>
    [Export] public string WaitingAt { get; set; } = "";

    public static AuctionPurchasedSMSG FromProto(global::Protocol.AuctionPurchasedSMSG proto)
    {
      return new AuctionPurchasedSMSG
      {
        ListingId = proto.ListingId,
        ItemId = proto.ItemId,
        Amount = proto.Amount,
        WaitingAt = proto.WaitingAt
      };
    }
  }
}
