using Godot;

namespace BestiaBehemothClient.Bnet.Message.Faction
{
  /// <summary>What the priest of the player's own temple offers. Sent again after every choice.</summary>
  [GlobalClass]
  public partial class TemplePriestSMSG : ISMSG
  {
    [Export] public ulong PriestEntityId { get; set; }
    [Export] public uint Level { get; set; }
    [Export] public uint Steps { get; set; }
    /// <summary>0 when the temple is fortified to the top.</summary>
    [Export] public long FortifyCoins { get; set; }
    /// <summary>The player gets up before this priest when it falls.</summary>
    [Export] public bool BoundHere { get; set; }
    [Export] public long CleanseCoins { get; set; }
    [Export] public uint Guards { get; set; }
    [Export] public uint GuardCap { get; set; }
    [Export] public long GuardCoins { get; set; }
    /// <summary>What the blessings the priest sells cost.</summary>
    [Export] public long InsightCoins { get; set; }
    [Export] public long LastRitesCoins { get; set; }

    public static TemplePriestSMSG FromProto(global::Protocol.TemplePriestSMSG proto)
    {
      return new TemplePriestSMSG
      {
        PriestEntityId = proto.PriestEntityId, Level = proto.Level, Steps = proto.Steps, FortifyCoins = proto.FortifyCoins,
        BoundHere = proto.BoundHere, CleanseCoins = proto.CleanseCoins,
        Guards = proto.Guards, GuardCap = proto.GuardCap, GuardCoins = proto.GuardCoins,
        InsightCoins = proto.InsightCoins, LastRitesCoins = proto.LastRitesCoins
      };
    }
  }
}
