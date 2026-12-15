using Godot;

namespace BestiaBehemothClient.Bnet.Message.Faction
{
  /// <summary>The master's rank and the running Covenant week, for the Order window.</summary>
  [GlobalClass]
  public partial class FactionStandingSMSG : ISMSG
  {
    /// <summary>The proto's FactionId; 0 for an unsworn master.</summary>
    [Export] public int Faction { get; set; }
    [Export] public int Rank { get; set; }
    [Export] public long RankPoints { get; set; }
    /// <summary>0 at the highest rank.</summary>
    [Export] public long NextRankPoints { get; set; }
    [Export] public int Week { get; set; }
    [Export] public bool Foothold { get; set; }
    [Export] public Godot.Collections.Array<CovenantBarInfo> Bars { get; set; } = [];
    /// <summary>0 when the Circle opposes nobody this week.</summary>
    [Export] public int CircleOpposes { get; set; }
    [Export] public Godot.Collections.Array<int> Ascendant { get; set; } = [];
    /// <summary>Where the world stands against its life span, in percent; 0 unless the World Gauge was read.</summary>
    [Export] public int TPercent { get; set; }

    public static FactionStandingSMSG FromProto(global::Protocol.FactionStandingSMSG proto)
    {
      var message = new FactionStandingSMSG
      {
        Faction = (int)proto.Faction,
        Rank = proto.Rank,
        RankPoints = proto.RankPoints,
        NextRankPoints = proto.NextRankPoints,
        Week = proto.Week,
        Foothold = proto.Foothold,
        CircleOpposes = (int)proto.CircleOpposes,
        TPercent = proto.TPercent,
      };
      foreach (var bar in proto.Bars)
      {
        message.Bars.Add(CovenantBarInfo.FromProto(bar));
      }
      foreach (var faction in proto.Ascendant)
      {
        message.Ascendant.Add((int)faction);
      }

      return message;
    }
  }
}
