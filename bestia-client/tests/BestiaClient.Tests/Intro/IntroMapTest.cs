using System.Collections.Generic;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Game.World.Mesh;
using BestiaBehemothClient.Intro;
using Xunit;

namespace BestiaBehemothClient.Tests.Intro
{
  public class IntroMapTest
  {
    private static readonly ChunkWrap Wrap = new(32, 32, true, true);

    [Fact]
    public void The_meadow_is_flat_at_ground_height()
    {
      var map = LocalZoneDriver.Map;

      for (var tile = IntroMap.MeadowFirstTile; tile <= IntroMap.MeadowLastTile; tile += 11)
      {
        Assert.Equal(IntroMap.GroundZ, SurfaceOf(map, tile, tile));
        Assert.Equal(IntroMap.GroundZ, SurfaceOf(map, IntroMap.MeadowLastTile - tile + IntroMap.MeadowFirstTile, tile));
      }
    }

    /// <summary>
    /// The client's own walk rules, from the spawn, reach the whole meadow and nothing else. Unloaded ground
    /// counts as walkable, so a gap in the mountains would let the player walk off the map.
    /// </summary>
    [Fact]
    public void The_walk_rules_keep_the_player_on_the_meadow()
    {
      var reached = FloodFillFromSpawn();

      Assert.Equal(100 * 100, reached.Count);
      foreach (var (x, y) in reached)
      {
        Assert.True(IntroMap.IsMeadow(x, y), $"tile {x},{y} is reachable but not on the meadow");
      }
    }

    [Fact]
    public void The_mountains_rise_far_above_the_meadow()
    {
      Assert.True(IntroMap.SurfaceAt(0, 0) > IntroMap.GroundZ + 40);
      Assert.True(IntroMap.SurfaceAt(IntroMap.MiddleTile, 0) > IntroMap.GroundZ + 40);
    }

    private static HashSet<(long X, long Y)> FloodFillFromSpawn()
    {
      var map = LocalZoneDriver.Map;
      var spawn = IntroMaster.SpawnTile();
      var reached = new HashSet<(long, long)> { (spawn.X, spawn.Y) };
      var open = new Queue<(long X, long Y, double Z)>();
      open.Enqueue((spawn.X, spawn.Y, spawn.Z));

      while (open.Count > 0)
      {
        var (x, y, z) = open.Dequeue();
        for (var dy = -1; dy <= 1; dy++)
        for (var dx = -1; dx <= 1; dx++)
        {
          var (toX, toY) = (x + dx, y + dy);
          if ((dx == 0 && dy == 0) || reached.Contains((toX, toY)))
          {
            continue;
          }

          var step = WalkRules.Check(map.Terrain, Wrap, WorldLayout.ChunkSize, WorldLayout.ChunkHeight,
            x, y, z, toX, toY, out var landing);
          Assert.NotEqual(WalkRules.Step.Unknown, step);

          if (step == WalkRules.Step.Allowed)
          {
            reached.Add((toX, toY));
            open.Enqueue((toX, toY, landing));
          }
        }
      }

      return reached;
    }

    private static double SurfaceOf(IntroMap map, int tileX, int tileY)
    {
      var chunk = map.ChunkAt(new ChunkKey(tileX / WorldLayout.ChunkSize, tileY / WorldLayout.ChunkSize, 0));
      return chunk.SurfaceHeightAt(tileX % WorldLayout.ChunkSize, tileY % WorldLayout.ChunkSize);
    }
  }
}
