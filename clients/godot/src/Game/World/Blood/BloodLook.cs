using Godot;

namespace BestiaBehemothClient.Game.World.Blood
{
  /// <summary>
  /// How the blood of a death looks. Tune it in the blood editor on the docs site, which copies its values in
  /// the form <c>blood_look.tres</c> is written in.
  /// </summary>
  [GlobalClass]
  public partial class BloodLook : Resource
  {
    private const string Path = "res://Game/World/Blood/blood_look.tres";

    [ExportGroup("Shape")]
    [Export] public BloodMasks Masks { get; set; } = BloodMasks.Shreds;

    /// <summary>Width of the main pool in metres. The spatter reaches further.</summary>
    [Export(PropertyHint.Range, "0.8,5,0.1")] public float Size { get; set; } = 2.0f;

    [Export(PropertyHint.Range, "0,1.2,0.05")] public float Spread { get; set; } = 0.5f;

    /// <summary>How much of the spatter flies one way: 0 is a ring all around, 1 a single jet.</summary>
    [Export(PropertyHint.Range, "0,1,0.05")] public float Spray { get; set; }

    [Export(PropertyHint.Range, "0,8,1")] public int Layers { get; set; } = 3;

    [Export(PropertyHint.Range, "0,160,2")] public int Drops { get; set; } = 30;

    [Export(PropertyHint.Range, "0,1,0.05")] public float Soft { get; set; } = 0.25f;

    [ExportGroup("Colour")]
    [Export] public Color Fresh { get; set; } = new(0.76f, 0.13f, 0.12f);

    [Export] public Color Dry { get; set; } = new(0.24f, 0.07f, 0.05f);

    [Export(PropertyHint.Range, "0,1,0.05")] public float Core { get; set; } = 0.7f;

    [Export(PropertyHint.Range, "0,1,0.05")] public float Rim { get; set; } = 0.6f;

    [Export(PropertyHint.Range, "0.2,1,0.01")] public float Opacity { get; set; } = 1.0f;

    [Export(PropertyHint.Range, "0,1,0.05")] public float Gloss { get; set; } = 0.4f;

    /// <summary>How strongly the stain colours the blades standing in it.</summary>
    [ExportGroup("Grass")]
    [Export(PropertyHint.Range, "0,1,0.05")] public float Blades { get; set; } = 0.5f;

    /// <summary>How far the blades in it lie down.</summary>
    [Export(PropertyHint.Range, "0,1,0.05")] public float Flat { get; set; } = 0.7f;

    public static BloodLook Load() => GD.Load<BloodLook>(Path);

    public BloodRecipe ToRecipe() => new()
    {
      Size = Size,
      Spread = Spread,
      Spray = Spray,
      Layers = Layers,
      Drops = Drops,
      Masks = Masks,
      Soft = Soft,
      Rim = Rim,
      Core = Core,
      Opacity = Opacity,
      Gloss = Gloss,
      Fresh = Fresh,
      Dry = Dry
    };
  }
}
