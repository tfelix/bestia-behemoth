using Godot;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>
  /// The material plain props share, and what one of them may change for itself: the instance uniforms of
  /// <c>prop.gdshaderinc</c>, so a colour costs no material of its own.
  /// </summary>
  public static class PropMaterial
  {
    private const string PlainPath = "res://Game/World/Props/prop.tres";

    private static readonly StringName ColourParameter = "prop_colour";
    private static readonly StringName GlowParameter = "prop_glow";
    private static readonly StringName DryParameter = "prop_dry";

    private static Material _plain;

    /// <summary>Without a texture: what it is drawn on gives it its colour.</summary>
    public static Material Plain => _plain ??= GD.Load<Material>(PlainPath);

    public static void Colour(GeometryInstance3D prop, Color colour, float glow = 0f)
    {
      prop.SetInstanceShaderParameter(ColourParameter, colour);
      if (glow > 0f)
      {
        prop.SetInstanceShaderParameter(GlowParameter, glow);
      }
    }

    public static void KeepDry(GeometryInstance3D prop) => prop.SetInstanceShaderParameter(DryParameter, 1f);
  }
}
