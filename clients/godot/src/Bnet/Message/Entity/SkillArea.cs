using Godot;

namespace BestiaBehemothClient.Bnet.Message.Entity
{
  /// <summary>The ground a cast touches: a square of tiles around the aimed one, or around the caster.</summary>
  /// <remarks>Its own file because Godot registers one <c>[GlobalClass]</c> per C# file.</remarks>
  [GlobalClass]
  public partial class SkillArea : GodotObject
  {
    /// <summary>Tiles in every direction from the centre one, so 1 is the 3x3 around it.</summary>
    [Export] public int Tiles { get; set; }

    /// <summary>Tiles past those a stray strike, like a meteor's, may still reach.</summary>
    [Export] public int StrayTiles { get; set; }

    [Export] public bool AroundCaster { get; set; }

    /// <summary>Whether it hurts players and their bestias. A player's area usually spares every one of them.</summary>
    [Export] public bool HarmsPlayers { get; set; }

    /// <summary>Null for a cast that hits no area.</summary>
    public static SkillArea FromProto(global::Protocol.SkillArea proto)
    {
      if (proto == null)
      {
        return null;
      }

      return new SkillArea
      {
        Tiles = (int)proto.Tiles,
        StrayTiles = (int)proto.StrayTiles,
        AroundCaster = proto.AroundCaster,
        HarmsPlayers = proto.HarmsPlayers
      };
    }
  }
}
