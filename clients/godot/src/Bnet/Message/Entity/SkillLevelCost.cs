using Godot;

namespace BestiaBehemothClient.Bnet.Message.Entity
{
  /// <summary>What one level of a skill costs to cast and how far it reaches, as the server charges it.</summary>
  /// <remarks>Its own file because Godot registers one <c>[GlobalClass]</c> per C# file.</remarks>
  [GlobalClass]
  public partial class SkillLevelCost : GodotObject
  {
    [Export] public int ManaCost { get; set; }
    [Export] public int StaminaCost { get; set; }
    [Export] public float CooldownSeconds { get; set; }
    [Export] public float CastTimeSeconds { get; set; }
    [Export] public int RangeTiles { get; set; }

    /// <summary>Null for a skill that hits no area.</summary>
    public SkillArea Area { get; set; }

    public static SkillLevelCost FromProto(global::Protocol.SkillLevelCost proto)
    {
      return new SkillLevelCost
      {
        ManaCost = (int)proto.ManaCost,
        StaminaCost = (int)proto.StaminaCost,
        CooldownSeconds = proto.CooldownSeconds,
        CastTimeSeconds = proto.CastTimeSeconds,
        RangeTiles = (int)proto.RangeTiles,
        Area = SkillArea.FromProto(proto.Area)
      };
    }
  }
}
