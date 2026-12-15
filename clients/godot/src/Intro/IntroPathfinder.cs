using System;
using System.Collections.Generic;
using Protocol;

namespace BestiaBehemothClient.Intro
{
  /// <summary>
  /// A* over tiles, eight ways, a diagonal costing √2 as the zone's walk graph charges it. Small and plain: the intro's
  /// valley is a few hundred tiles across.
  /// </summary>
  public static class IntroPathfinder
  {
    /// <summary>Enough to cross the whole valley; a target further than this is treated as unreachable.</summary>
    private const int MaxVisitedTiles = 40_000;

    private static readonly (int X, int Y)[] Neighbours =
    {
      (1, 0), (-1, 0), (0, 1), (0, -1), (1, 1), (1, -1), (-1, 1), (-1, -1)
    };

    /// <param name="landingOf">The height a step lands at, or null where the step is refused.</param>
    /// <returns>The steps from <paramref name="from"/> (not included) to <paramref name="to"/>, or null if none.</returns>
    public static List<Vec3> Find(Vec3 from, Vec3 to, Func<Vec3, Vec3, double?> landingOf)
    {
      var start = (from.X, from.Y);
      var goal = (to.X, to.Y);
      var open = new PriorityQueue<(long X, long Y), double>();
      var cost = new Dictionary<(long, long), double> { [start] = 0 };
      var cameFrom = new Dictionary<(long, long), (long, long)>();
      var standing = new Dictionary<(long, long), Vec3> { [start] = from };

      open.Enqueue(start, Distance(start, goal));
      while (open.TryDequeue(out var tile, out _) && cost.Count < MaxVisitedTiles)
      {
        if (tile == goal)
        {
          return Walk(goal, start, cameFrom, standing);
        }

        foreach (var (dx, dy) in Neighbours)
        {
          var next = (tile.X + dx, tile.Y + dy);
          var landing = landingOf(standing[tile], new Vec3 { X = next.Item1, Y = next.Item2, Z = standing[tile].Z });
          if (landing == null)
          {
            continue;
          }

          var nextCost = cost[tile] + (dx != 0 && dy != 0 ? Math.Sqrt(2.0) : 1.0);
          if (cost.TryGetValue(next, out var known) && known <= nextCost)
          {
            continue;
          }

          cost[next] = nextCost;
          cameFrom[next] = tile;
          standing[next] = new Vec3 { X = next.Item1, Y = next.Item2, Z = (long)Math.Round(landing.Value) };
          open.Enqueue(next, nextCost + Distance(next, goal));
        }
      }

      return null;
    }

    private static List<Vec3> Walk(
      (long, long) goal, (long, long) start, Dictionary<(long, long), (long, long)> cameFrom,
      Dictionary<(long, long), Vec3> standing)
    {
      var steps = new List<Vec3>();
      for (var tile = goal; tile != start; tile = cameFrom[tile])
      {
        steps.Add(standing[tile]);
      }

      steps.Reverse();
      return steps;
    }

    /// <summary>Octile distance: the cost of the shortest walk with nothing in the way.</summary>
    private static double Distance((long X, long Y) a, (long X, long Y) b)
    {
      var dx = Math.Abs(a.X - b.X);
      var dy = Math.Abs(a.Y - b.Y);
      return Math.Max(dx, dy) + (Math.Sqrt(2.0) - 1.0) * Math.Min(dx, dy);
    }
  }
}
