namespace BestiaBehemothClient.Game.World
{
  /// <summary>
  /// The visual layers that let a decal land on the ground without painting whoever stands on it. The names are
  /// in <c>project.godot</c>.
  /// </summary>
  public static class RenderLayers
  {
    /// <summary>What everything is drawn on.</summary>
    public const uint Everything = 1u;

    public const uint Terrain = 1u << 9;

    public const uint Grass = 1u << 10;
  }
}
