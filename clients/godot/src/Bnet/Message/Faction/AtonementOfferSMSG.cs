using Godot;

namespace BestiaBehemothClient.Bnet.Message.Faction
{
  /// <summary>What atoning at a Shrine of Atonement costs, and the bestias the master may give up.</summary>
  [GlobalClass]
  public partial class AtonementOfferSMSG : ISMSG
  {
    [Export] public ulong ShrineEntityId { get; set; }
    [Export] public long Coins { get; set; }
    /// <summary>The lowest level the bestia given up may have.</summary>
    [Export] public uint BestiaLevel { get; set; }
    [Export] public Godot.Collections.Array<AtonementBestiaInfo> Bestias { get; set; } = [];

    public static AtonementOfferSMSG FromProto(global::Protocol.AtonementOfferSMSG proto)
    {
      var message = new AtonementOfferSMSG
      {
        ShrineEntityId = proto.ShrineEntityId, Coins = proto.Coins, BestiaLevel = proto.BestiaLevel
      };
      foreach (var bestia in proto.Bestias)
      {
        message.Bestias.Add(AtonementBestiaInfo.FromProto(bestia));
      }

      return message;
    }
  }
}
