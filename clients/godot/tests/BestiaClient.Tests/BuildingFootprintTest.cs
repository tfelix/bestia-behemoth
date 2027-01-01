using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Bnet.Message.Map;
using BestiaBehemothClient.Game.World.Mesh;
using BestiaBehemothClient.Game.World.Prefabs;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  /// <summary>Which ground belongs to the building someone is in, and which to the one next door.</summary>
  public class BuildingFootprintTest
  {
    private const int Cottage = 1;
    private const int House = 2;
    private const int LCottage = 19;
    private const long Floor = 40;

    [Theory]
    [InlineData(0)]
    [InlineData(1)]
    [InlineData(2)]
    [InlineData(3)]
    public void APrefabCoversTheCellsUnderItsRoofPiecesAndNoOthers(int turns)
    {
      var (footprint, entries) = Place(LCottage, 100, 200, turns);

      var roofed = CellsUnderRoofs(entries);

      for (var x = 80; x < 120; x++)
      for (var y = 180; y < 220; y++)
      {
        Assert.Equal(roofed.Contains((x, y)), footprint.Contains(x, y));
      }
    }

    [Theory]
    [InlineData(0)]
    [InlineData(1)]
    [InlineData(2)]
    [InlineData(3)]
    public void EveryPieceOfAPrefabStandsInItsFootprint(int turns)
    {
      var (footprint, entries) = Place(House, 100, 200, turns);

      Assert.All(entries, e => Assert.True(footprint.Contains(e.Position.X, e.Position.Z), $"{e.Kind} at {e.Position}"));
    }

    [Fact]
    public void SomeoneOnTheRoofIsNotInTheBuilding()
    {
      var (footprint, _) = Place(Cottage, 100, 200, 0);

      Assert.True(footprint.Covers(102, 203, Floor));
      Assert.False(footprint.Covers(102, 203, Floor + 3));
      Assert.False(footprint.Covers(99, 203, Floor));
    }

    [Theory]
    [InlineData(0f, 1.5f)]
    [InlineData(-0.4f, 1.5f)]
    [InlineData(1.4f, 1.5f)]
    [InlineData(1.6f, 4.5f)]
    [InlineData(3.5f, 4.5f)]
    public void TheCutIsOverThePlayersStorey(float feetOverFloor, float cutOverFloor)
    {
      var (footprint, _) = Place(House, 100, 200, 0);

      Assert.Equal(Floor + cutOverFloor, footprint.CutHeightOver(Floor + feetOverFloor), 0.001f);
    }

    [Fact]
    public void ALooseBuildingIsWhatItsRoofsJoin()
    {
      var cells = new StructureCells();
      // Two roofs side by side, and a third with a cell of sky between.
      cells.ReplaceColumn(default, new[] { Roof(1, 10, 10), Roof(2, 12, 10), Roof(3, 15, 10) });

      var footprint = BuildingFootprint.Around(cells, 10, 10, Floor, (_, _) => false);

      Assert.True(footprint.Contains(13, 11));
      Assert.False(footprint.Contains(14, 10));
      Assert.False(footprint.Contains(15, 10));
      Assert.Equal(Floor + 3, footprint.Top);
      Assert.Null(BuildingFootprint.Around(cells, 14, 10, Floor, (_, _) => false));
    }

    [Fact]
    public void ALooseBuildingEndsWhereATownHouseItTouchesBegins()
    {
      var cells = new StructureCells();
      cells.ReplaceColumn(default, new[] { Roof(1, 10, 10), Roof(2, 12, 10) });

      var footprint = BuildingFootprint.Around(cells, 10, 10, Floor, (x, _) => x >= 12);

      Assert.True(footprint.Contains(11, 10));
      Assert.False(footprint.Contains(12, 10));
    }

    [Fact]
    public void TheMaskHasTheBuildingInItsMiddle()
    {
      var (footprint, _) = Place(LCottage, -7, 200, 1);

      var mask = footprint.Mask();

      for (var x = 0; x < BuildingFootprint.MaskSize; x++)
      for (var y = 0; y < BuildingFootprint.MaskSize; y++)
      {
        var isSet = mask[y * BuildingFootprint.MaskSize + x] > 0;
        Assert.Equal(footprint.Contains(footprint.MaskX + x, footprint.MaskY + y), isSet);
        Assert.False(isSet && (x < 32 || y < 32 || x >= 96 || y >= 96));
      }
    }

    private static (BuildingFootprint Footprint, List<ChunkStaticEntitiesSMSG.Entry> Entries) Place(
      int id, long x, long y, int turns)
    {
      Assert.True(ShippedPrefabs.Catalogue.TryGet(id, out var prefab));
      var placement = new ChunkStructuresSMSG.PrefabPlacement(id, turns, x, y, Floor);

      return (BuildingFootprint.Of(prefab, placement), PrefabCatalogue.EntriesOf(prefab, placement).ToList());
    }

    private static HashSet<(long, long)> CellsUnderRoofs(IEnumerable<ChunkStaticEntitiesSMSG.Entry> entries) => entries
      .Where(e => e.Kind == StructurePieces.Roof)
      .SelectMany(e => StructurePieces.Rasterize(
        e.Kind, e.Position.X, e.Position.Z, e.Position.Y, StructurePieces.QuarterTurnsOf(e.Yaw)))
      .Select(c => (c.X, c.Y))
      .ToHashSet();

    private static ChunkStaticEntitiesSMSG.Entry Roof(long id, int x, int y) => new()
    {
      EntityId = id, Kind = StructurePieces.Roof, Position = new Godot.Vector3I(x, (int)Floor + 3, y)
    };
  }
}
