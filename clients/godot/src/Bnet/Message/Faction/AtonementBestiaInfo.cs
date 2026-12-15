using Godot;

namespace BestiaBehemothClient.Bnet.Message.Faction
{
  /// <summary>One bestia a master may give up at a Shrine of Atonement, see atonement_offer_smsg.proto.</summary>
  [GlobalClass]
  public partial class AtonementBestiaInfo : Resource
  {
    [Export] public ulong PlayerBestiaId { get; set; }
    [Export] public uint MobId { get; set; }
    /// <summary>Empty for a bestia its master never named.</summary>
    [Export] public string Name { get; set; } = "";
    [Export] public uint Level { get; set; }
    [Export] public bool Stored { get; set; }

    public static AtonementBestiaInfo FromProto(global::Protocol.AtonementOfferSMSG.Types.Bestia proto)
    {
      return new AtonementBestiaInfo
      {
        PlayerBestiaId = proto.PlayerBestiaId,
        MobId = proto.MobId,
        Name = proto.Name,
        Level = proto.Level,
        Stored = proto.Stored,
      };
    }
  }
}
