using System;
using System.Collections.Generic;
using BestiaBehemothClient.Bnet.Message.Map;
using BestiaBehemothClient.Game.World.Mesh;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>
  /// Which props of each column can be drawn, now that this or that slab of its ground has arrived.
  /// </summary>
  /// <remarks>
  /// A column's props arrive in one batch, and its ground slab by slab. The first slab lets the batch be drawn, less
  /// what stands in a slab still on its way; each later slab adds its own props, so the column is not drawn again.
  /// </remarks>
  public sealed class PropGround
  {
    /// <summary>Column -> the slabs its props have been stood on. No entry for a column not drawn yet.</summary>
    private readonly Dictionary<ChunkKey, HashSet<int>> _stoodOn = new();

    /// <summary>Has the column drawn as a whole again, because its props changed or it left the view.</summary>
    public void Forget(ChunkKey column) => _stoodOn.Remove(column);

    public void Clear() => _stoodOn.Clear();

    /// <summary>
    /// The props to draw now, or null if nothing has arrived for them. They are counted as drawn from here on.
    /// </summary>
    /// <param name="entries">Everything that stands in the column.</param>
    /// <param name="isHeld">Whether a chunk is here.</param>
    /// <param name="isAwaited">
    /// Whether a chunk is on its way. A prop in one that is neither is drawn at the height the server gave it.
    /// </param>
    /// <param name="replaces">Whether they are the whole column rather than an addition to what is drawn.</param>
    public List<ChunkStaticEntitiesSMSG.Entry> Take(
      ChunkKey column, IReadOnlyList<ChunkStaticEntitiesSMSG.Entry> entries,
      Func<ChunkKey, bool> isHeld, Func<ChunkKey, bool> isAwaited, out bool replaces)
    {
      replaces = !_stoodOn.TryGetValue(column, out var stoodOn);

      var arrived = new HashSet<int>();
      var awaited = new HashSet<int>();
      var seen = new HashSet<int>();
      foreach (var entry in entries)
      {
        var slab = SlabOf(entry);
        if (!seen.Add(slab))
        {
          continue;
        }

        var chunk = new ChunkKey(column.X, column.Y, slab);
        if (isHeld(chunk))
        {
          arrived.Add(slab);
        }
        else if (isAwaited(chunk))
        {
          awaited.Add(slab);
        }
      }

      if (stoodOn != null)
      {
        arrived.ExceptWith(stoodOn);
      }

      if (arrived.Count == 0)
      {
        return null;
      }

      if (replaces)
      {
        _stoodOn[column] = stoodOn = new HashSet<int>();
      }

      stoodOn.UnionWith(arrived);

      var drawn = new List<ChunkStaticEntitiesSMSG.Entry>();
      foreach (var entry in entries)
      {
        // Building pieces are placed by their voxel and joined to each other, so they are drawn together at once.
        var isPiece = StructurePieces.IsPiece(entry.Kind);
        if (replaces ? isPiece || !awaited.Contains(SlabOf(entry)) : !isPiece && arrived.Contains(SlabOf(entry)))
        {
          drawn.Add(entry);
        }
      }

      return drawn;
    }

    /// <summary>The slab an entry stands in. Rounded down, since a cave below sea level has a negative voxel z.</summary>
    private static int SlabOf(ChunkStaticEntitiesSMSG.Entry entry) =>
      (int)Math.Floor((double)entry.Position.Y / WorldLayout.ChunkHeight);
  }
}
