using System;
using System.Collections.Generic;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>
  /// The chunks whose collider still has to be built, handed out nearest to the player first.
  /// </summary>
  /// <remarks>
  /// Building one takes a millisecond or two of the main thread, and crossing a chunk border asks for a whole row.
  /// </remarks>
  public sealed class ColliderQueue
  {
    private readonly HashSet<ChunkKey> _wanted = new();

    public int Count => _wanted.Count;

    public void Add(ChunkKey key) => _wanted.Add(key);

    public void Remove(ChunkKey key) => _wanted.Remove(key);

    public void Clear() => _wanted.Clear();

    /// <summary>Takes the chunk nearest to <paramref name="anchor"/>, or returns false if none is left.</summary>
    public bool TryTakeNearest(ChunkKey anchor, ChunkWrap wrap, out ChunkKey nearest)
    {
      nearest = default;
      var best = int.MaxValue;

      foreach (var key in _wanted)
      {
        var dx = wrap.DeltaX(anchor.X, key.X);
        var dy = wrap.DeltaY(anchor.Y, key.Y);

        // The slab only breaks ties between columns equally far away.
        var distance = (dx * dx + dy * dy) * 4 + Math.Min(3, Math.Abs(key.Z - anchor.Z));
        if (distance < best)
        {
          best = distance;
          nearest = key;
        }
      }

      return best != int.MaxValue && _wanted.Remove(nearest);
    }
  }
}
