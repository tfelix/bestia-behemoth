using System;
using System.Collections.Generic;
using BestiaBehemothClient.Bnet.Message.Map;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Game.World.Mesh;
using BestiaBehemothClient.Game.World.Prefabs;
using Godot;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  /// <summary>
  /// The shipped cottage built from the client's own <c>prefabs.json</c> and walked by the client's step rule, in each
  /// of its turns: the server's <c>PrefabWalkTest</c> from this side.
  /// </summary>
  public class PrefabWalkRulesTest
  {
    private const int Size = TerrainFixtures.Size;
    private const int Height = TerrainFixtures.Height;
    private const byte Granite = 4;
    private const int Cottage = 1;

    /// <summary>Mid-chunk, so the cottage stays in the one chunk whichever way it turns. Stood on at 40.</summary>
    private const long OriginX = 15;
    private const long OriginY = 15;
    private const long Floor = 40;

    private static readonly PrefabCatalogue Catalogue = ShippedPrefabs.Catalogue;

    [Theory]
    [InlineData(0)]
    [InlineData(1)]
    [InlineData(2)]
    [InlineData(3)]
    public void TheDoorLetsYouInAndTheWallBesideItDoesNot(int turns)
    {
      Assert.True(Catalogue.TryGet(Cottage, out var cottage));
      var cells = Built(cottage, turns);
      const int doorX = 2;

      foreach (var x in new[] { doorX, doorX + 1 })
      {
        var (insideX, insideY) = At(x, 0, turns);
        var (stepX, stepY) = At(x, -1, turns);
        Assert.Equal(WalkRules.Step.Allowed, Check(cells, stepX, stepY, insideX, insideY));
        Assert.Equal(WalkRules.Step.Allowed, Check(cells, insideX, insideY, stepX, stepY));
        Assert.True(cells.HasRoofOver(insideX, insideY, Floor), "indoors, under the roof");
        Assert.False(cells.HasRoofOver(stepX, stepY, Floor), "on the doorstep, under the sky");
      }

      foreach (var x in new[] { doorX - 1, doorX + 2 })
      {
        var (besideX, besideY) = At(x, 0, turns);
        var (outsideX, outsideY) = At(x, -1, turns);
        Assert.Equal(WalkRules.Step.Refused, Check(cells, outsideX, outsideY, besideX, besideY));
      }

      var (backX, backY) = At(1, cottage.Depth - 1, turns);
      var (behindX, behindY) = At(1, cottage.Depth, turns);
      Assert.Equal(WalkRules.Step.Refused, Check(cells, behindX, behindY, backX, backY));
    }

    /// <summary>The prefab's pieces as a column delivers them: Godot's axis order, so the server's y is z.</summary>
    private static StructureCells Built(PrefabCatalogue.Prefab prefab, int turns)
    {
      var entries = new List<ChunkStaticEntitiesSMSG.Entry>();
      var id = 1;
      foreach (var piece in PrefabCatalogue.Place(prefab, OriginX, OriginY, Floor, turns))
      {
        entries.Add(new ChunkStaticEntitiesSMSG.Entry
        {
          EntityId = -id++,
          Kind = piece.Kind,
          Position = new Vector3I((int)piece.X, (int)piece.Z, (int)piece.Y),
          Yaw = (float)(piece.Turns * Math.PI / 2)
        });
      }

      var cells = new StructureCells();
      cells.ReplaceColumn(new ChunkKey(0, 0, 0), entries);
      return cells;
    }

    /// <summary>Where the prefab's own cell lands: the pieces' rotation, one turn taking x+ to y-.</summary>
    private static (long X, long Y) At(long x, long y, int turns) => turns switch
    {
      0 => (OriginX + x, OriginY + y),
      1 => (OriginX + y, OriginY - x),
      2 => (OriginX - x, OriginY - y),
      _ => (OriginX - y, OriginY + x)
    };

    private static WalkRules.Step Check(StructureCells cells, long fromX, long fromY, long toX, long toY)
    {
      return WalkRules.Check(FlatGround(), ChunkWrap.None, Size, Height, fromX, fromY, Floor, toX, toY, out _, cells);
    }

    /// <summary>Granite up to voxel 39, so the ground is stood on at 40.</summary>
    private static FakeChunkSource FlatGround()
    {
      var blocks = new byte[Size * Size * Height];
      var occupancy = new byte[Size * Size * Height];
      for (var column = 0; column < Size * Size; column++)
      {
        for (var z = 0; z < Floor; z++)
        {
          blocks[column * Height + z] = Granite;
          occupancy[column * Height + z] = 255;
        }
      }

      var source = new FakeChunkSource();
      source.Put(new VoxelChunk(0, 0, 0, Size, Height, blocks, occupancy));
      return source;
    }
  }
}
