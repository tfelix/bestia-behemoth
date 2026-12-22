using BestiaBehemothClient.Game.World.Blood;
using Godot;

namespace BestiaBehemothClient.Game.Entity.Gore
{
  /// <summary>What flies off besides the pieces of the body itself.</summary>
  public enum LumpShape
  {
    /// <summary>A crumpled chunk: meat or rubble.</summary>
    Rough,

    /// <summary>A round blob.</summary>
    Round,

    /// <summary>A six-sided nut.</summary>
    Part
  }

  /// <summary>
  /// How bodies of one kind come apart. A species names its style and may bring a colour of its own, so a new
  /// species needs no new style. Tried out with <c>Dev/GoreHarness</c>.
  /// </summary>
  [GlobalClass]
  public partial class GoreStyle : Resource
  {
    /// <summary>What comes out of the body, for a species without a colour of its own.</summary>
    [Export] public Color Colour { get; set; } = new(0.47f, 0.03f, 0.035f);

    /// <summary>Into how many pieces the body breaks, 0 to leave only lumps of it.</summary>
    [ExportGroup("Pieces")]
    [Export(PropertyHint.Range, "0,24,1")] public int Pieces { get; set; } = 9;

    /// <summary>How far the cuts stray from a straight one, in metres.</summary>
    [Export(PropertyHint.Range, "0,0.3,0.01")] public float CutRoughness { get; set; } = 0.05f;

    /// <summary>The cut faces. See-through for the colour that comes out of the body.</summary>
    [Export] public Color InsideColour { get; set; } = new(0.0f, 0.0f, 0.0f, 0.0f);

    [ExportGroup("Lumps")]
    [Export(PropertyHint.Range, "0,40,1")] public int Lumps { get; set; } = 6;

    [Export] public LumpShape LumpShape { get; set; } = LumpShape.Rough;

    /// <summary>Width of the largest lump, as a share of the body's.</summary>
    [Export(PropertyHint.Range, "0.02,0.6,0.01")] public float LumpSize { get; set; } = 0.18f;

    /// <summary>See-through for the colour that comes out of the body.</summary>
    [Export] public Color LumpColour { get; set; } = new(0.0f, 0.0f, 0.0f, 0.0f);

    /// <summary>One of the entity uber shader, white: it is tinted.</summary>
    [Export] public ShaderMaterial LumpMaterial { get; set; }

    /// <summary>How fast everything flies apart, in m/s for a body one metre wide.</summary>
    [ExportGroup("Flight")]
    [Export(PropertyHint.Range, "0,12,0.1")] public float Burst { get; set; } = 2.6f;

    [Export(PropertyHint.Range, "0,12,0.1")] public float Lift { get; set; } = 3.4f;

    /// <summary>How much faster it flies away from whoever struck.</summary>
    [Export(PropertyHint.Range, "0,12,0.1")] public float Push { get; set; } = 2.2f;

    [Export(PropertyHint.Range, "0,30,0.5")] public float Spin { get; set; } = 9.0f;

    [Export(PropertyHint.Range, "0,1,0.05")] public float Bounce { get; set; } = 0.2f;

    [Export(PropertyHint.Range, "0,1,0.05")] public float Friction { get; set; } = 0.8f;

    /// <summary>How flat a lump lands, 0 for a hard one.</summary>
    [Export(PropertyHint.Range, "0,0.8,0.05")] public float Squash { get; set; }

    [ExportGroup("Stains")]
    [Export] public BloodMasks Masks { get; set; } = BloodMasks.Shreds;

    /// <summary>Width of the pool under the body, as a share of the body's. 0 leaves none.</summary>
    [Export(PropertyHint.Range, "0,4,0.05")] public float PoolSize { get; set; } = 1.6f;

    /// <summary>Width of the stain where a piece lands, as a share of the body's. 0 leaves none.</summary>
    [Export(PropertyHint.Range, "0,2,0.05")] public float DripSize { get; set; } = 0.5f;

    /// <summary>A one-shot burst, tinted like what comes out of the body.</summary>
    [ExportGroup("Spray")]
    [Export] public PackedScene Spray { get; set; }

    /// <summary>The colour for what is see-through in this style.</summary>
    public static Color Or(Color own, Color fallback) => own.A > 0.0f ? own : fallback;
  }
}
