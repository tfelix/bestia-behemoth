using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Game.World.Mesh;
using BestiaBehemothClient.Intro;
using Xunit;
using L = BestiaBehemothClient.Intro.IntroLayout;

namespace BestiaBehemothClient.Tests.Intro
{
  public class IntroMapTest
  {
    private static readonly HashSet<(long X, long Y)> Reachable = FloodFillFromSpawn();

    [Fact]
    public void Open_ground_is_flat_at_ground_height()
    {
      foreach (var area in new[] { L.Arena, L.Home, L.Forest, L.NorthPath, L.WestPath })
      {
        // Two tiles in: the edges themselves stray.
        Assert.Equal(IntroMap.GroundZ, SurfaceOf(area.Left + 2, area.Top + 2));
        Assert.Equal(IntroMap.GroundZ, SurfaceOf(area.Right - 2, area.Bottom - 2));
      }
    }

    /// <summary>The cliff's foot is not a ruled line: along one edge, the first open tile moves.</summary>
    [Fact]
    public void Area_edges_are_uneven()
    {
      var firstOpenRows = new System.Collections.Generic.HashSet<int>();
      for (var x = L.Home.Left + 5; x < L.Home.Right - 5; x++)
      {
        var y = L.Home.Top - 5;
        while (!L.IsOpen(x, y))
        {
          y++;
        }

        firstOpenRows.Add(y);
      }

      Assert.True(firstOpenRows.Count >= 3, $"the home's north edge sits on only {firstOpenRows.Count} rows");
    }

    [Fact]
    public void Every_area_can_be_walked_to_from_the_spawn()
    {
      foreach (var area in new[] { L.Arena, L.Home, L.Forest, L.NorthPath, L.WestPath })
      {
        Assert.Contains((area.CentreX, area.CentreY + 3), Reachable);
      }
    }

    /// <summary>
    /// Unloaded ground counts as walkable for the client, so a gap in the cliffs would let the player walk off the
    /// map. Only open ground is reachable, and none of it next to the map's edge.
    /// </summary>
    [Fact]
    public void Only_open_ground_can_be_reached()
    {
      foreach (var (x, y) in Reachable)
      {
        Assert.True(L.IsOpen(x, y), $"tile {x},{y} is reachable but not open ground");
        Assert.InRange(x, 2, IntroMap.TilesAcross - 3);
        Assert.InRange(y, 2, IntroMap.TilesAcross - 3);
      }
    }

    /// <summary>
    /// The mesher starts a cliff's rise half a tile out from it, so a body on the tile beside the cliff, or one tile further
    /// out, stood in the rock.
    /// </summary>
    [Fact]
    public void No_reachable_tile_lies_within_two_of_the_cliff()
    {
      foreach (var (x, y) in Reachable)
      {
        for (var dy = -2; dy <= 2; dy++)
        for (var dx = -2; dx <= 2; dx++)
        {
          var (nx, ny) = (x + dx, y + dy);
          var cliff = !L.IsOpen(nx, ny) && !L.IsInPond(nx, ny) && !L.IsInStream(nx, ny);
          Assert.False(cliff, $"tile {x},{y} is reachable and next to the cliff at {nx},{ny}");
        }
      }
    }

    /// <summary>
    /// The pond's stepped shore left a vertex over the water beside each corner of the bank with only air and water
    /// in reach, and it was drawn as grey wedges on the mud.
    /// </summary>
    [Fact]
    public void No_ground_is_drawn_in_the_grey_of_an_unknown_material()
    {
      foreach (var key in LocalZoneDriver.Map.Keys)
      {
        var terrain = SurfaceNets.Build(LocalZoneDriver.Map.Terrain, key, BlockAppearance.Current, 1.0f, IntroMap.Wrap).Terrain;
        for (var i = 0; terrain != null && i < terrain.Vertices.Length; i++)
        {
          Assert.True(terrain.SlotWeights0[i * 4] < 255, $"chunk {key} draws its vertex at {terrain.Vertices[i]} grey");
        }
      }
    }

    [Fact]
    public void The_boulders_close_the_canyon_to_the_north()
    {
      Assert.DoesNotContain(Reachable, tile => L.IsInCanyon(tile.X, tile.Y));
      Assert.Contains((L.NorthPath.CentreX, L.Arena.Top + 2), Reachable);
    }

    /// <summary>So its bends hide where it ends: the canyon runs on to the map's edge, far past the boulders.</summary>
    [Fact]
    public void The_canyon_winds_to_the_edge_of_the_map()
    {
      Assert.True(L.IsInCanyon((long)L.CanyonCentreX(0), 0));
      Assert.True(L.IsOpen((long)L.CanyonCentreX(0), 0));
      Assert.True(L.Arena.Top >= 40);
      Assert.True(System.Math.Abs(L.CanyonCentreX(L.Arena.Top / 2.0) - L.NorthPath.CentreX) > 6);
    }

    /// <summary>The pond's rim can be waded; its middle and the stream are too deep.</summary>
    [Fact]
    public void Deep_water_cannot_be_walked()
    {
      Assert.DoesNotContain((L.PondCentreX, L.PondCentreY), Reachable);
      var x = L.Home.Right - 6;
      var streamY = (long)System.Math.Floor(L.StreamCentreY(x));
      Assert.DoesNotContain((x, streamY), Reachable);
      Assert.Contains((x, streamY - 4), Reachable);
    }

    [Fact]
    public void The_cliffs_rise_far_above_the_ground()
    {
      Assert.True(SurfaceOf(0, 0) > IntroMap.GroundZ + 30);
      // Between the arena, the forest and both paths: about 18 tiles from any of them.
      Assert.True(SurfaceOf(96, 182) > IntroMap.GroundZ + 30);
    }

    [Fact]
    public void Trees_stand_in_every_area_and_boulders_in_the_pass()
    {
      var props = LocalZoneDriver.Map.Keys
        .Select(LocalZoneDriver.Map.PropsIn)
        .Where(batch => batch != null)
        .SelectMany(batch => batch.Entries.Select(e =>
          (e.Kind, X: batch.Pos.X * WorldLayout.ChunkSize + (int)e.LocalX, Y: batch.Pos.Y * WorldLayout.ChunkSize + (int)e.LocalY)))
        .ToList();

      foreach (var area in new[] { L.Arena, L.Home, L.Forest })
      {
        Assert.Contains(props, p => p.Kind == IntroProps.TreeKind && area.Contains(p.X, p.Y));
      }

      Assert.Contains(props, p => p.Kind == IntroProps.BoulderKind && L.IsInCanyon(p.X, p.Y));
      Assert.All(props, p => Assert.True(L.IsOpen(p.X, p.Y), $"prop at {p.X},{p.Y} stands in a cliff"));
    }

    /// <summary>The master wakes up behind a shut door.</summary>
    [Fact]
    public void Only_the_house_can_be_walked_before_its_door_opens()
    {
      var inside = FloodFillFromSpawn(doorOpen: false);

      Assert.All(inside, tile => Assert.True(IntroHouse.Room.Contains(tile.X, tile.Y), $"tile {tile} is outside the house"));
      Assert.True(inside.Count > IntroHouse.Room.Inside(IntroHouse.Room.CentreX, IntroHouse.Room.CentreY) * 10);
    }

    /// <summary>The trail through the home bends round to the house's door instead of ending beside the house.</summary>
    [Fact]
    public void The_trail_leads_to_the_house_door()
    {
      Assert.Equal(PackedEarth, TopBlockOf(IntroHouse.DoorX, IntroHouse.Room.Bottom + 2));
      Assert.NotEqual(PackedEarth, TopBlockOf(IntroHouse.Room.Left - 2, L.WestPath.CentreY));
    }

    private const int PackedEarth = 63;

    /// <summary>Ground standing above the meadow: the scree at the cliff's foot, and the cliff itself.</summary>
    internal static bool IsRaised(long tileX, long tileY)
    {
      var chunk = LocalZoneDriver.Map.ChunkAt(new ChunkKey((int)(tileX / WorldLayout.ChunkSize), (int)(tileY / WorldLayout.ChunkSize), 0));
      return chunk.BlockAt((int)(tileX % WorldLayout.ChunkSize), (int)(tileY % WorldLayout.ChunkSize), IntroMap.GroundZ)
             != VoxelChunk.AirBlockId;
    }

    private static int TopBlockOf(int tileX, int tileY)
    {
      var chunk = LocalZoneDriver.Map.ChunkAt(new ChunkKey(tileX / WorldLayout.ChunkSize, tileY / WorldLayout.ChunkSize, 0));
      return chunk.BlockAt(tileX % WorldLayout.ChunkSize, tileY % WorldLayout.ChunkSize, IntroMap.GroundZ - 1);
    }

    private static HashSet<(long X, long Y)> FloodFillFromSpawn(bool doorOpen = true)
    {
      var map = LocalZoneDriver.Map.Fork();
      if (doorOpen)
      {
        map.OpenHouseDoor();
      }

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

          if (map.CanStep(x, y, z, toX, toY, out var landing))
          {
            reached.Add((toX, toY));
            open.Enqueue((toX, toY, landing));
          }
        }
      }

      return reached;
    }

    private static double SurfaceOf(int tileX, int tileY)
    {
      var chunk = LocalZoneDriver.Map.ChunkAt(new ChunkKey(tileX / WorldLayout.ChunkSize, tileY / WorldLayout.ChunkSize, 0));
      return chunk.SurfaceHeightAt(tileX % WorldLayout.ChunkSize, tileY % WorldLayout.ChunkSize);
    }
  }
}
