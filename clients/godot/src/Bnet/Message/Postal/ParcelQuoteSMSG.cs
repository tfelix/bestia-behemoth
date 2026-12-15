using Godot;

namespace BestiaBehemothClient.Bnet.Message.Postal
{
  /// <summary>What a parcel costs and when it arrives at the latest.</summary>
  [GlobalClass]
  public partial class ParcelQuoteSMSG : ISMSG
  {
    [Export] public string RecipientName { get; set; } = "";
    [Export] public string DestinationName { get; set; } = "";
    [Export] public int WeightUnits { get; set; }
    [Export] public long Fee { get; set; }
    [Export] public long LatestArrivalEpochSeconds { get; set; }

    /// <summary>1.5% of the gold sent along.</summary>
    [Export] public long NoteFee { get; set; }

    /// <summary>Set when this quotes forwarding that parcel, not a new one.</summary>
    [Export] public ulong ForwardParcelId { get; set; }

    public static ParcelQuoteSMSG FromProto(global::Protocol.ParcelQuoteSMSG proto)
    {
      return new ParcelQuoteSMSG
      {
        RecipientName = proto.RecipientName,
        DestinationName = proto.DestinationName,
        WeightUnits = proto.WeightUnits,
        Fee = proto.Fee,
        LatestArrivalEpochSeconds = proto.LatestArrivalEpochSeconds,
        NoteFee = proto.NoteFee,
        ForwardParcelId = proto.ForwardParcelId
      };
    }
  }
}
