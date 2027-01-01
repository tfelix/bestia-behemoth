using System;
using System.Collections.Generic;

namespace BestiaBehemothClient.Game.World.Mesh
{
  /// <summary>
  /// Whether a walker could get from one tile to another by <see cref="WalkRules"/>, as far as a short search can
  /// tell: ground on top of a cliff, or outside a room whose door is shut, cannot be walked to.
  /// </summary>
  /// <remarks>
  /// Searched from the far tile towards the walker, nearest-first, so open ground ends in about as many steps as
  /// tiles lie between. Every tile one search visits shares its answer, so the next tile under a moving cursor
  /// is usually settled in a step or two. A search that runs out of steps counts as unreachable: a cliff joins
  /// up with more cliff all the way round, and only gives up that way. The answers are forgotten after a few
  /// seconds, as the walker moves on and doors open. A tile is told apart by its floor as well: a room and the one
  /// over it share their columns.
  /// </remarks>
  public sealed class ReachProbe
  {
    private const int MaxExpansions = 192;

    /// <summary>From or to a built floor: the way may lead round both storeys of a house to find its stairs.</summary>
    private const int MaxExpansionsIndoors = 768;

    /// <summary>A walker's height is a whole voxel and lags on a slope, but stays within this of the floor.</summary>
    private const double SameStorey = 2.5;

    private const ulong ForgetAfterMillis = 3000;

    private static readonly (int X, int Y)[] Straight = { (1, 0), (-1, 0), (0, 1), (0, -1) };

    private readonly HashSet<(long X, long Y, long Z)> _reachable = new();
    private readonly HashSet<(long X, long Y, long Z)> _unreachable = new();
    private ulong _rememberedSince;
    private (long X, long Y) _walkerTile;

    public bool CanReach(
      IChunkSource source, ChunkWrap wrap, StructureCells cells, int chunkSize, int chunkHeight,
      (long X, long Y) walker, double walkerZ, (long X, long Y) target, double targetZ, ulong nowMillis)
    {
      Forget(walker, nowMillis);

      var goal = Node(target.X, target.Y, targetZ);
      if (_reachable.Contains(goal))
      {
        return true;
      }

      if (_unreachable.Contains(goal))
      {
        return false;
      }

      var visited = new HashSet<(long X, long Y, long Z)> { goal };
      var open = new PriorityQueue<(long X, long Y, double Z), long>();
      open.Enqueue((target.X, target.Y, targetZ), Distance(target, walker));

      var limit = IsOnPiece(cells, walker, walkerZ) || IsOnPiece(cells, target, targetZ) ? MaxExpansionsIndoors : MaxExpansions;
      for (var expansions = 0; expansions < limit && open.Count > 0; expansions++)
      {
        var (x, y, z) = open.Dequeue();
        var isAtWalker = (x, y) == walker && Math.Abs(z - walkerZ) < SameStorey;
        if (isAtWalker || _reachable.Contains(Node(x, y, z)))
        {
          _reachable.UnionWith(visited);
          return true;
        }

        foreach (var (dx, dy) in Straight)
        {
          var next = (X: x + dx, Y: y + dy);
          var step = WalkRules.Check(source, wrap, chunkSize, chunkHeight, x, y, z, next.X, next.Y,
            out var landing, cells);
          if (step == WalkRules.Step.Unknown)
          {
            // Ground not streamed here: the server would let the step through, so the walk is taken on trust.
            _reachable.UnionWith(visited);
            return true;
          }

          if (step == WalkRules.Step.Allowed && visited.Add(Node(next.X, next.Y, landing)))
          {
            open.Enqueue((next.X, next.Y, landing), Distance(next, walker));
          }
        }
      }

      // Everything this search stepped on is joined to the tile asked about, so it shares the answer.
      _unreachable.UnionWith(visited);

      return false;
    }

    private static (long X, long Y, long Z) Node(long x, long y, double surface) => (x, y, (long)Math.Floor(surface));

    /// <summary>A half cell's floor is rounded up into the cell over it.</summary>
    private static bool IsOnPiece(StructureCells cells, (long X, long Y) tile, double z)
    {
      var feet = (long)Math.Floor(z);
      return cells != null && (cells.FillAt(tile.X, tile.Y, feet) > 0 || cells.FillAt(tile.X, tile.Y, feet - 1) > 0);
    }

    private void Forget((long X, long Y) walker, ulong nowMillis)
    {
      // A walker who jumped further than a step stands somewhere the answers were not about.
      var jumped = Math.Abs(walker.X - _walkerTile.X) > 1 || Math.Abs(walker.Y - _walkerTile.Y) > 1;
      _walkerTile = walker;
      if (!jumped && nowMillis - _rememberedSince < ForgetAfterMillis)
      {
        return;
      }

      _reachable.Clear();
      _unreachable.Clear();
      _rememberedSince = nowMillis;
    }

    private static long Distance((long X, long Y) a, (long X, long Y) b) =>
      Math.Abs(a.X - b.X) + Math.Abs(a.Y - b.Y);
  }
}
