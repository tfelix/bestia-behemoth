using System;
using System.Linq;
using BestiaBehemothClient.Game.World.Mesh;
using BestiaBehemothClient.Game.World.Prefabs;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  /// <summary>What a building gets beyond its pieces: posts at its corners, windows along its sides.</summary>
  public class WallPostsTest
  {
    private const int Cottage = 1;

    private static readonly PrefabCatalogue Catalogue = ShippedPrefabs.Catalogue;

    [Theory]
    [InlineData(0)]
    [InlineData(1)]
    [InlineData(2)]
    [InlineData(3)]
    public void AWallsEndsAreThoseOfTheBorderItBlocks(int turns)
    {
      var (from, to) = WallPosts.EndsOf(new PrefabCatalogue.Piece(StructurePieces.Wall, 5, 5, 40, turns));

      // The cells on both sides of the border meet at each of its ends.
      var cells = StructurePieces.Rasterize(StructurePieces.Wall, 5, 5, 40, turns);
      var alongX = from.Y == to.Y;
      var first = alongX ? cells.Min(c => c.X) : cells.Min(c => c.Y);
      var line = alongX ? cells.Max(c => c.Y) : cells.Max(c => c.X);

      Assert.Equal(first, Math.Min(alongX ? from.X : from.Y, alongX ? to.X : to.Y));
      Assert.Equal(first + 2, Math.Max(alongX ? from.X : from.Y, alongX ? to.X : to.Y));
      Assert.Equal(line, alongX ? from.Y : from.X);
    }

    [Theory]
    [InlineData(0)]
    [InlineData(1)]
    [InlineData(2)]
    [InlineData(3)]
    public void ACottageHasAPostAtEachOfItsFourCorners(int turns)
    {
      Assert.True(Catalogue.TryGet(Cottage, out var cottage));

      var posts = WallPosts.Of(PrefabCatalogue.Place(cottage, 15, 15, 40, turns)).Select(p => p.At);

      var roof = PrefabCatalogue.RoofsOf(cottage, 15, 15, 40, turns).Single();
      var corners =
        from x in new[] { roof.MinX, roof.MinX + roof.SizeX }
        from y in new[] { roof.MinZ, roof.MinZ + roof.SizeZ }
        select new WallPosts.Corner((long)x, (long)y, 40);
      Assert.Equal(corners.ToHashSet(), posts.ToHashSet());
    }

    [Fact]
    public void AWallStandingAloneHasAPostAtBothEnds()
    {
      Assert.Equal(2, WallPosts.Of(new[] { new PrefabCatalogue.Piece(StructurePieces.Wall, 5, 5, 40, 0) }).Count);
    }

    [Fact]
    public void ACottageHasAWindowInEverySecondWallAndNoneNextToACorner()
    {
      Assert.True(Catalogue.TryGet(Cottage, out var cottage));

      var windows = cottage.Pieces.Where(p => p.Variant == PrefabCatalogue.WindowVariant).ToList();

      // Five walls to a ten metre side: the second and the fourth.
      Assert.Equal(new long[] { 2, 6 }, windows.Where(p => p.Turns == 0).Select(p => p.Y).OrderBy(y => y));
      Assert.Equal(2, windows.Count(p => p.Turns == 2));
      // Three walls at the back: the middle one. The front has its door there.
      Assert.Single(windows, p => p.Turns == 3);
      Assert.Equal(5, windows.Count);
    }
  }
}
