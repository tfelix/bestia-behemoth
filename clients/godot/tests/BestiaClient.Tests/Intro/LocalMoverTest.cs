using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Bnet.Message;
using BestiaBehemothClient.Intro;
using Protocol;
using Xunit;

namespace BestiaBehemothClient.Tests.Intro
{
  /// <summary>
  /// The intro walks its master by zone-server's rules (<c>ClientLeg</c>, <c>MoveSystem</c>, <c>Path</c>). A
  /// difference shows in the client as a walk that snaps back.
  /// </summary>
  /// <remarks>Walks open ground in the home, south-west of the house, where no tree or wall stands in the way.</remarks>
  public class LocalMoverTest
  {
    private const float Tick = 0.05f;

    private readonly Vec3 _spawn = new() { X = 175, Y = 215, Z = IntroMap.GroundZ };
    private readonly LocalMover _mover;
    private List<ComponentDelta> _lastTick = new();

    public LocalMoverTest()
    {
      _mover = new LocalMover(LocalZoneDriver.Map.Fork(), _spawn, IntroMaster.Speed);
    }

    [Fact]
    public void The_clients_own_steps_are_echoed_unchanged()
    {
      var leg = Line(_spawn, 1, 0, 5);

      Move(leg);
      var path = NextPaths(1).Single();

      Assert.Equal(leg, DeltaPathConvert.Decode(path.Path));
    }

    [Fact]
    public void A_walk_into_the_mountains_stops_at_their_foot()
    {
      // Into the cliff between the home and the arena, which no way leads into.
      Move(Line(_spawn, 0, -1, 30));
      var path = DeltaPathConvert.Decode(NextPaths(1).Single().Path);

      // Stopped before the scree at the cliff's foot, which strays a little either side of the home's edge.
      Assert.InRange(path[^1].Y, IntroLayout.Home.Top - 2, IntroLayout.Home.Top + 3);
      Assert.True(IntroMapTest.IsRaised(path[^1].X, path[^1].Y - 1));
      Assert.All(path, tile => Assert.Equal(IntroMap.GroundZ, tile.Z));
    }

    [Fact]
    public void A_click_past_the_clients_steps_is_walked_to_the_end()
    {
      var target = new Vec3 { X = _spawn.X + 12, Y = _spawn.Y, Z = _spawn.Z };

      Move(Line(_spawn, 1, 0, 3), target);
      var path = DeltaPathConvert.Decode(NextPaths(1).Single().Path);

      Assert.Equal(12, path.Count);
      Assert.Equal(target.X, path[^1].X);
    }

    /// <summary>A click the straight line cannot reach is walked around the cliffs, as the zone's pathfinder would.</summary>
    [Fact]
    public void A_click_around_a_corner_finds_its_way_there()
    {
      var target = new Vec3 { X = IntroLayout.NorthPath.CentreX, Y = IntroLayout.NorthPath.Top + 20, Z = _spawn.Z };

      Move(Line(_spawn, -1, -1, 1), target);
      var path = DeltaPathConvert.Decode(NextPaths(1).Single().Path);

      Assert.Equal((target.X, target.Y), (path[^1].X, path[^1].Y));
      var from = _spawn;
      foreach (var step in path)
      {
        Assert.True(System.Math.Abs(step.X - from.X) <= 1 && System.Math.Abs(step.Y - from.Y) <= 1, $"{from} to {step} is no step");
        Assert.True(IntroLayout.IsOpen(step.X, step.Y), $"{step} is in the cliff");
        from = step;
      }
    }

    /// <summary>Ten tiles at four a second: the stop comes on the tick the tenth step is paid for.</summary>
    [Fact]
    public void Arrival_comes_after_distance_over_speed()
    {
      Move(Line(_spawn, 1, 0, 10));

      var stopTick = TickUntil(paths => paths.Any(p => p.StopPosition != null), 200);

      Assert.Equal(50, stopTick);
      Assert.Equal(_spawn.X + 10, _lastTick.Single(c => c.Path != null).Path.StopPosition.X);
    }

    [Fact]
    public void A_diagonal_step_costs_the_longer_ground_it_covers()
    {
      Move(Line(_spawn, 1, 1, 10));

      var stopTick = TickUntil(paths => paths.Any(p => p.StopPosition != null), 200);

      // 10 * sqrt(2) = 14.14 tiles at 4 per second is 3.54 s.
      Assert.Equal(71, stopTick);
    }

    [Fact]
    public void A_long_walk_resyncs_the_position_every_eight_steps()
    {
      Move(Line(_spawn, 1, 0, 20));

      var positions = Enumerable.Range(0, 100).SelectMany(_ => TickOnce())
        .Where(c => c.Position != null)
        .Select(c => c.Position.Position.X)
        .ToList();

      Assert.Equal(new long[] { _spawn.X + 8, _spawn.X + 16 }, positions);
    }

    [Fact]
    public void A_stop_mid_walk_ends_on_the_tile_reached()
    {
      Move(Line(_spawn, 1, 0, 10));
      for (var i = 0; i < 12; i++)
      {
        TickOnce();
      }

      _mover.Move(new MoveEntity { EntityId = IntroMaster.EntityId });
      var stop = NextPaths(1).Single();

      Assert.Null(stop.Path);
      Assert.Equal(_spawn.X + 2, stop.StopPosition.X);
    }

    /// <summary>A click mid-walk starts on the tile being stepped onto, and the walk carries on from there.</summary>
    [Fact]
    public void A_click_mid_walk_joins_the_walk_on_the_tile_being_stepped_onto()
    {
      Move(Line(_spawn, 1, 0, 10));
      for (var i = 0; i < 6; i++)
      {
        TickOnce();
      }

      var joining = new Vec3 { X = _spawn.X + 2, Y = _spawn.Y, Z = _spawn.Z };
      var turn = new List<Vec3> { joining };
      turn.AddRange(Line(joining, 0, 1, 4));
      Move(turn);
      var path = DeltaPathConvert.Decode(NextPaths(1).Single().Path);

      Assert.Equal(joining, path[0]);
      Assert.Equal(_spawn.Y + 4, path[^1].Y);
      Assert.Equal(joining.X, path[^1].X);
    }

    private void Move(List<Vec3> leg, Vec3 target = null)
    {
      var move = new MoveEntity { EntityId = IntroMaster.EntityId, FirstLeg = DeltaPathConvert.Encode(leg) };
      move.Waypoints.Add(target ?? leg[^1]);
      _mover.Move(move);
    }

    private List<ComponentDelta> TickOnce() => _lastTick = _mover.Tick(Tick);

    private List<PathComponentSMSG> NextPaths(int ticks) =>
      Enumerable.Range(0, ticks).SelectMany(_ => TickOnce()).Where(c => c.Path != null).Select(c => c.Path).ToList();

    private int TickUntil(System.Func<List<PathComponentSMSG>, bool> done, int limit)
    {
      for (var tick = 1; tick <= limit; tick++)
      {
        if (done(NextPaths(1)))
        {
          return tick;
        }
      }

      return -1;
    }

    private static List<Vec3> Line(Vec3 from, int dx, int dy, int steps) => Enumerable.Range(1, steps)
      .Select(i => new Vec3 { X = from.X + dx * i, Y = from.Y + dy * i, Z = from.Z })
      .ToList();
  }
}
