using Godot;

namespace BestiaBehemothClient.Bnet.Message.Faction
{
  /// <summary>One Order's Covenant this week, see faction_standing_smsg.proto.</summary>
  [GlobalClass]
  public partial class CovenantBarInfo : Resource
  {
    /// <summary>The proto's FactionId: 1 Chaos, 2 Eternity, 3 Circle.</summary>
    [Export] public int Faction { get; set; }
    [Export] public long Score { get; set; }
    /// <summary>0 in the Foothold.</summary>
    [Export] public long Quota { get; set; }
    /// <summary>The proto's CovenantResultId: 0 none, 1 Foothold, 2 missed, 3 met, 4 exceeded.</summary>
    [Export] public int LastWeek { get; set; }
    [Export] public int AdvantagePoints { get; set; }

    public static CovenantBarInfo FromProto(global::Protocol.CovenantBar proto)
    {
      return new CovenantBarInfo
      {
        Faction = (int)proto.Faction,
        Score = proto.Score,
        Quota = proto.Quota,
        LastWeek = (int)proto.LastWeek,
        AdvantagePoints = proto.AdvantagePoints,
      };
    }
  }
}
