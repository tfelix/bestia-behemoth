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
  /// <summary>Clicks inside the shipped two-storey house, whose stairwell is its back two rows.</summary>
  public class StructurePointerTest
  {
    private const int Size = TerrainFixtures.Size;
    private const int Height = TerrainFixtures.Height;
    private const int House = 2;
    private const long OriginX = 6;
    private const long OriginY = 6;
    private const long Ground = 40;
    private const double Upstairs = Ground + 3.5;

    private readonly FakeChunkSource _terrain = FlatGround();
    private readonly StructureCells _house = Built();

    [Fact]
    public void AClickUpstairsMeetsTheFloorAndNotTheGroundUnderIt()
    {
      var spot = Click(4.5, 3.5, cutAbove: Upstairs + 1.5);

      Assert.Equal((OriginX + 4, OriginY + 3), (spot.Value.X, spot.Value.Y));
      Assert.Equal(Upstairs, spot.Value.Z, 2);
    }

    [Fact]
    public void AClickDownstairsPassesTheStoreyThatIsNotDrawn()
    {
      Assert.Null(Click(4.5, 3.5, cutAbove: Ground + 1.5));
    }

    [Fact]
    public void TheStairsAreMetWholeThoughTheStoreyAboveIsNotDrawn()
    {
      var top = Click(5.5, 10.5, cutAbove: Ground + 1.5);

      Assert.Equal(Ground + 3, top.Value.Z, 2);
    }

    [Fact]
    public void EveryStepLeadsUpFromBelowAndDownFromAbove()
    {
      for (var x = 0; x < 6; x++)
      {
        foreach (var y in new[] { 10, 11 })
        {
          var step = Click(x + 0.5, y + 0.5, cutAbove: Upstairs + 1.5).Value;

          Assert.Equal(Upstairs, OtherEnd(step, Ground).Value.Z, 2);
          Assert.Equal(Ground, OtherEnd(step, Upstairs).Value.Z, 2);
        }
      }
    }

    [Fact]
    public void AFloorIsNoStairs()
    {
      Assert.Null(OtherEnd(Click(4.5, 3.5, cutAbove: Upstairs + 1.5).Value, Upstairs));
    }

    [Fact]
    public void TheRoomOverheadIsReachedButNotTheRoof()
    {
      var walker = (OriginX + 4, OriginY + 3);

      Assert.True(CanReach(walker, Ground, walker, Upstairs));
      Assert.True(CanReach(walker, Upstairs, walker, Ground));
      Assert.False(CanReach(walker, Ground, walker, Ground + 6.25));
    }

    [Fact]
    public void TheFootOfTheStairsIsUnderTheRoof()
    {
      Assert.True(_house.HasRoofOver(OriginX, OriginY + 10, Ground));
      Assert.True(_house.HasRoofOver(OriginX, OriginY + 10, Ground - 1), "feet rounded down into the floor");
      Assert.False(_house.HasRoofOver(OriginX + 2, OriginY - 1, Ground), "on the doorstep");
    }

    /// <summary>A click from straight above the house's own cell, with what stands higher than a height not drawn.</summary>
    private StructurePointer.Spot? Click(double x, double y, double cutAbove)
    {
      return StructurePointer.FloorOnRay(
        _house, OriginX + x, OriginY + y, Ground + 20, 0, 0, -1, 20, (_, _, z) => z > cutAbove);
    }

    private StructurePointer.Spot? OtherEnd(StructurePointer.Spot step, double walkerZ)
    {
      return StructurePointer.OtherEndOfStairs(_terrain, ChunkWrap.None, Size, Height, _house, step, walkerZ);
    }

    private bool CanReach((long, long) walker, double walkerZ, (long, long) target, double targetZ)
    {
      return new ReachProbe().CanReach(_terrain, ChunkWrap.None, _house, Size, Height, walker, walkerZ, target, targetZ, 0);
    }

    private static StructureCells Built()
    {
      Assert.True(ShippedPrefabs.Catalogue.TryGet(House, out var prefab));
      var entries = new List<ChunkStaticEntitiesSMSG.Entry>();
      foreach (var piece in PrefabCatalogue.Place(prefab, OriginX, OriginY, Ground, 0))
      {
        entries.Add(new ChunkStaticEntitiesSMSG.Entry
        {
          EntityId = entries.Count + 1,
          Kind = piece.Kind,
          Position = new Vector3I((int)piece.X, (int)piece.Z, (int)piece.Y),
          Yaw = (float)(piece.Turns * Math.PI / 2)
        });
      }

      var cells = new StructureCells();
      cells.ReplaceColumn(new ChunkKey(0, 0, 0), entries);
      return cells;
    }

    /// <summary>Granite up to voxel 39, so the ground is stood on at 40.</summary>
    private static FakeChunkSource FlatGround()
    {
      const byte granite = 4;
      var blocks = new byte[Size * Size * Height];
      var occupancy = new byte[Size * Size * Height];
      for (var column = 0; column < Size * Size; column++)
      {
        Array.Fill(blocks, granite, column * Height, (int)Ground);
        Array.Fill(occupancy, byte.MaxValue, column * Height, (int)Ground);
      }

      var source = new FakeChunkSource();
      source.Put(new VoxelChunk(0, 0, 0, Size, Height, blocks, occupancy));
      return source;
    }
  }
}
