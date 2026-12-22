using System;
using System.Linq;
using BestiaBehemothClient.Game.World.Blood;
using Godot;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  /// <summary>
  /// That the client mixes a stain exactly as the blood editor on the docs site does. The expected numbers were
  /// printed by the editor's <c>blood-splat.js</c> for the same values, masks and size.
  /// </summary>
  public class BloodSplatTest
  {
    private const int Pixels = 128;

    private static readonly BloodRecipe WetPool = new()
    {
      Size = 2.0,
      Spread = 0.55,
      Spray = 0.1,
      Layers = 3,
      Drops = 34,
      Masks = BloodMasks.Shreds,
      Soft = 0.25,
      Rim = 0.65,
      Core = 0.7,
      Opacity = 0.97,
      Gloss = 0.4,
      Fresh = new Color(0xC2 / 255.0f, 0x21 / 255.0f, 0x1E / 255.0f),
      Dry = new Color(0x3D / 255.0f, 0x13 / 255.0f, 0x0D / 255.0f)
    };

    [Theory]
    [InlineData(1, 0.0, 553576, 3282, 146.71, 184.08)]
    [InlineData(1, 0.3, 525929, 3282, 60.14, 233.29)]
    [InlineData(1, 0.8, 47175, 619, 42.98, 245.0)]
    [InlineData(3, 0.0, 573214, 3366, 146.43, 183.70)]
    [InlineData(3, 0.3, 543846, 3368, 60.17, 233.21)]
    [InlineData(3, 0.8, 51664, 623, 42.88, 245.0)]
    public void AStainIsTheOneTheDocsEditorShows(
      int seed, double age, int alphaSum, int covered, double meanRed, double meanRoughness)
    {
      var splat = new BloodSplat(WetPool, Masks(), seed, Pixels);
      var colour = splat.ColourAt(age);
      var surface = splat.SurfaceAt(age);
      var shown = Enumerable.Range(0, Pixels * Pixels).Where(i => colour[i * 4 + 3] > 0).ToList();

      // Single against double precision moves a value on a rounding edge by one, never more.
      Assert.InRange(shown.Sum(i => colour[i * 4 + 3]), alphaSum - 30, alphaSum + 30);
      Assert.InRange(shown.Count, covered - 2, covered + 2);
      Assert.Equal(meanRed, shown.Average(i => colour[i * 4]), 0.1);
      Assert.Equal(meanRoughness, shown.Average(i => surface[i * 3 + 1]), 0.1);
    }

    [Fact]
    public void GroundBesideTheStainKeepsTheColourSoFilteringLeavesNoDarkEdge()
    {
      var colour = new BloodSplat(WetPool, Masks(), 1, Pixels).ColourAt(0.0);

      Assert.Equal(new byte[] { 0xC2, 0x21, 0x1E, 0 }, colour[..4]);
    }

    [Fact]
    public void AStainIsGoneAtTheEndOfItsLife()
    {
      var colour = new BloodSplat(WetPool, Masks(), 1, Pixels).ColourAt(1.0);

      Assert.All(Enumerable.Range(0, Pixels * Pixels), i => Assert.Equal(0, colour[i * 4 + 3]));
    }

    [Fact]
    public void AMaskAtlasOfAnotherSizeIsRefused()
    {
      Assert.Throws<ArgumentException>(() => new BloodSplat(WetPool, new byte[16], 1, Pixels));
    }

    /// <summary>A lopsided ball in each cell, in place of the splats: the test cannot read the client's image.</summary>
    private static byte[] Masks()
    {
      const int Width = BloodSplat.AtlasColumns * BloodSplat.AtlasCell;
      var atlas = new byte[Width * BloodSplat.AtlasRows * BloodSplat.AtlasCell];

      for (var i = 0; i < atlas.Length; i++)
      {
        var x = i % Width;
        var y = i / Width;
        var cell = y / BloodSplat.AtlasCell * BloodSplat.AtlasColumns + x / BloodSplat.AtlasCell;
        var dx = x % BloodSplat.AtlasCell - 64;
        var dy = y % BloodSplat.AtlasCell - 64;
        var distance = dx * dx + dy * dy + (dx > 0 ? cell * 90 : 0);

        atlas[i] = (byte)Math.Clamp(255 - distance / 16, 0, 255);
      }

      return atlas;
    }
  }
}
