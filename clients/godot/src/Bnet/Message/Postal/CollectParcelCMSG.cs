using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Postal
{
  /// <summary>Takes a parcel's goods into the bag, as many as fit.</summary>
  [Godot.GlobalClass]
  public partial class CollectParcelCMSG : ICMSG
  {
    public ulong PostmasterEntityId { get; set; }
    public ulong ParcelId { get; set; }

    /// <summary>The lines to take, by <c>ParcelGoodsEntry.SlotId</c>. Empty takes all.</summary>
    public Godot.Collections.Array<long> SlotIds { get; set; } = [];

    public override Envelope ToEnvelope()
    {
      var collect = new global::Protocol.CollectParcelCMSG { PostmasterEntityId = PostmasterEntityId, ParcelId = ParcelId };
      foreach (var slotId in SlotIds)
      {
        collect.SlotIds.Add((ulong)slotId);
      }

      return new Envelope { CollectParcel = collect };
    }
  }
}
