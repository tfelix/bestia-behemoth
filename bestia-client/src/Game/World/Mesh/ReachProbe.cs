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
  /// seconds, as the walker moves on and doors open.
  /// </remarks>
  public sealed class ReachProbe
  {
    private const int MaxExpansions = 192;
    private const ulong ForgetAfterMillis = 3000;

    private static readonly (int X, int Y)[] Straight = { (1, 0), (-1, 0), (0, 1), (0, -1) };

    private readonly HashSet<(long X, long Y)> _reachable = new();
    private readonly HashSet<(long X, long Y)> _unreachable = new();
    private ulong _rememberedSince;
    private (long X, long Y) _walkerTile;

    public bool CanReach(
      IChunkSource source, ChunkWrap wrap, StructureCells cells, int chunkSize, int chunkHeight,
      (long X, long Y) walker, (long X, long Y) target, double targetZ, ulong nowMillis)
    {
      Forget(walker, nowMillis);

      if (_reachable.Contains(target))
      {
        return true;
      }

      if (_unreachable.Contains(target))
      {
        return false;
      }

      var visited = new HashSet<(long X, long Y)> { target };
      var open = new PriorityQueue<(long X, long Y, double Z), long>();
      open.Enqueue((target.X, target.Y, targetZ), Distance(target, walker));

      for (var expansions = 0; expansions < MaxExpansions && open.Count > 0; expansions++)
      {
        var (x, y, z) = open.Dequeue();
        if ((x, y) == walker || _reachable.Contains((x, y)))
        {
          _reachable.UnionWith(visited);
          return true;
        }

        foreach (var (dx, dy) in Straight)
        {
          var next = (x + dx, y + dy);
          if (visited.Contains(next))
          {
            continue;
          }

          var step = WalkRules.Check(source, wrap, chunkSize, chunkHeight, x, y, z, next.Item1, next.Item2,
            out var landing, cells);
          if (step == WalkRules.Step.Unknown)
          {
            // Ground not streamed here: the server would let the step through, so the walk is taken on trust.
            _reachable.UnionWith(visited);
            return true;
          }

          if (step == WalkRules.Step.Allowed)
          {
            visited.Add(next);
            open.Enqueue((next.Item1, next.Item2, landing), Distance(next, walker));
          }
        }
      }

      // Everything this search stepped on is joined to the tile asked about, so it shares the answer.
      _unreachable.UnionWith(visited);

      return false;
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
