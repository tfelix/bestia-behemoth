using Godot;

namespace BestiaBehemothClient.Bnet.Message.Entity
{
  /// <summary>
  /// Represents a single entry in an entity's merged skill list.
  /// </summary>
  [GlobalClass]
  public partial class SkillListEntry : GodotObject
  {
    [Export] public ulong SkillId { get; set; }
    [Export] public uint Level { get; set; }

    /// <summary>The Potency band of a learned skill: 0 for none, then Faint = 1 to Overwhelming = 5.</summary>
    [Export] public uint PotencyBand { get; set; }

    /// <summary>Held for a single cast, like a spell copied with Plagiarism, rather than learned.</summary>
    [Export] public bool Temporary { get; set; }

    /// <summary>Granted by a worn Learned Trick essence, for as long as it is worn.</summary>
    [Export] public bool FromEssence { get; set; }

    /// <summary>Held by the master's Order, like Kindle, for as long as it stays sworn.</summary>
    [Export] public bool FromOrder { get; set; }

    /// <summary>
    /// What a cast costs at each level, Lv. 1 first, for a skill whose script prices its levels differently.
    /// Empty for every other skill, whose single values the Attack DB holds.
    /// </summary>
    [Export] public Godot.Collections.Array<SkillLevelCost> LevelCosts { get; set; } = [];

    /// <summary>
    /// Creates a SkillListEntry from protobuf data
    /// </summary>
    public static SkillListEntry FromProto(global::Protocol.SkillListEntry protoEntry)
    {
      var levelCosts = new Godot.Collections.Array<SkillLevelCost>();
      foreach (var cost in protoEntry.LevelCosts)
      {
        levelCosts.Add(SkillLevelCost.FromProto(cost));
      }

      return new SkillListEntry
      {
        SkillId = protoEntry.SkillId,
        Level = protoEntry.Level,
        PotencyBand = protoEntry.PotencyBand,
        Temporary = protoEntry.Temporary,
        FromEssence = protoEntry.FromEssence,
        FromOrder = protoEntry.FromOrder,
        LevelCosts = levelCosts
      };
    }
  }
}
