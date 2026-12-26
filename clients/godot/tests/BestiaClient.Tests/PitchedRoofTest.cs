using System;
using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Game.World.Prefabs;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  /// <summary>The roof drawn over a prefab building: where its ridge runs, which way its faces look, what it covers.</summary>
  public class PitchedRoofTest
  {
    private const float Eaves = 13f;
    private const float Tolerance = 1e-4f;

    private static readonly PrefabCatalogue Catalogue = ShippedPrefabs.Catalogue;

    [Fact]
    public void AGableRidgeRunsAlongTheLongSideAtHalfTheSpanTimesThePitch()
    {
      // Six across and ten long: the ridge runs along z, three in from the west wall.
      var roof = new PitchedRoof.Spec(PitchedRoof.Shape.Gable, 100f, 200f, 6f, 10f, Eaves);
      var slopes = PitchedRoof.Slopes(roof);

      Assert.Equal(2, slopes.Count);
      var ridge = slopes.SelectMany(s => new[] { s.RidgeA, s.RidgeB }).ToList();
      Assert.All(ridge, v => Assert.Equal(Eaves + PitchedRoof.Seat + 3f * PitchedRoof.Pitch, v.Y, Tolerance));
      Assert.All(ridge, v => Assert.Equal(103f, v.X, Tolerance));
      Assert.Equal(200f - PitchedRoof.Overhang, ridge.Min(v => v.Z), Tolerance);
      Assert.Equal(210f + PitchedRoof.Overhang, ridge.Max(v => v.Z), Tolerance);
    }

    [Fact]
    public void SlopesFaceTheSkyAndGableEndsFaceAwayFromTheHouse()
    {
      var roof = new PitchedRoof.Spec(PitchedRoof.Shape.Gable, 0f, 0f, 10f, 6f, Eaves);

      Assert.All(PitchedRoof.Slopes(roof), s => Assert.True(s.Normal.Y > 0.5f, $"{s.Normal}"));

      var ends = PitchedRoof.GableEnds(roof);
      Assert.Equal(2, ends.Count);
      Assert.All(ends, e => Assert.True(Math.Sign(e.Outward.X) == Math.Sign(e.Apex.X - 5f), $"{e}"));
    }

    [Fact]
    public void AHipRoofSlopesOnAllFourSidesToAShortenedRidge()
    {
      var roof = new PitchedRoof.Spec(PitchedRoof.Shape.Hip, 0f, 0f, 18f, 12f, Eaves);
      var slopes = PitchedRoof.Slopes(roof);

      Assert.Equal(4, slopes.Count);
      Assert.All(slopes, s => Assert.True(s.Normal.Y > 0.5f, $"{s.Normal}"));
      Assert.Empty(PitchedRoof.GableEnds(roof));

      var ridge = slopes.SelectMany(s => new[] { s.RidgeA, s.RidgeB }).ToList();
      Assert.Equal(6f, ridge.Min(v => v.X), Tolerance);
      Assert.Equal(12f, ridge.Max(v => v.X), Tolerance);
    }

    [Fact]
    public void AFlatRoofDrawsNothingOfItsOwn()
    {
      Assert.Empty(RoofShell.Of(new PitchedRoof.Spec(PitchedRoof.Shape.Flat, 0f, 0f, 16f, 12f, Eaves)));
    }

    [Theory]
    [InlineData(PitchedRoof.Shape.Gable, 6f, 10f)]
    [InlineData(PitchedRoof.Shape.Gable, 14f, 8f)]
    [InlineData(PitchedRoof.Shape.Hip, 18f, 12f)]
    [InlineData(PitchedRoof.Shape.Hip, 10f, 10f)]
    public void EveryDrawnTriangleIsWoundClockwiseSeenFromItsNormal(PitchedRoof.Shape shape, float sizeX, float sizeZ)
    {
      var faces = RoofShell.Of(new PitchedRoof.Spec(shape, 0f, 0f, sizeX, sizeZ, Eaves));

      Assert.NotEmpty(faces);
      foreach (var face in faces)
      {
        Assert.Equal(1f, face.Normal.Length(), Tolerance);
        Assert.All(RoofShell.TrianglesOf(face), t =>
          Assert.True((t[1].At - t[0].At).Cross(t[2].At - t[0].At).Dot(face.Normal) < 0f, $"{face}"));
      }
    }

    [Theory]
    [InlineData(1, 0)]
    [InlineData(1, 1)]
    [InlineData(1, 2)]
    [InlineData(1, 3)]
    [InlineData(LHouse, 0)]
    [InlineData(LHouse, 1)]
    [InlineData(LHouse, 2)]
    [InlineData(LHouse, 3)]
    public void TheRoofsCoverExactlyTheCellsTheTurnedHouseStandsOn(int prefabId, int turns)
    {
      Assert.True(Catalogue.TryGet(prefabId, out var house));
      var roofs = PrefabCatalogue.RoofsOf(house, 15, 15, 40, turns);

      // The roof pieces cover the footprint; their 2 x 2 cells, turned, are the house's own.
      var pieces = PrefabCatalogue.Place(house, 15, 15, 40, turns)
        .Where(p => p.Kind == Game.World.Mesh.StructurePieces.Roof)
        .SelectMany(p => Game.World.Mesh.StructurePieces.Rasterize(p.Kind, p.X, p.Y, p.Z, p.Turns))
        .ToList();
      var roofed = new HashSet<(long, long)>();
      foreach (var spec in roofs)
      {
        Assert.Equal(pieces.Min(c => c.Z), spec.Eaves, Tolerance);
        for (var x = 0; x < (int)spec.SizeX; x++)
        {
          for (var y = 0; y < (int)spec.SizeZ; y++)
          {
            Assert.True(roofed.Add(((long)spec.MinX + x, (long)spec.MinZ + y)), "two roofs over one cell");
          }
        }
      }

      Assert.Equal(house.Wings.Count, roofs.Count);
      Assert.True(roofed.SetEquals(pieces.Select(c => (c.X, c.Y))));
    }

    private const int LHouse = 20;
  }
}
