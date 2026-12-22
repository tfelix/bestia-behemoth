using System;
using System.Collections.Generic;

namespace BestiaBehemothClient.Game.World.Blood
{
  /// <summary>
  /// Which deaths to draw blood for: the ones seen here, and the ones the server's blood levels tell of.
  /// </summary>
  /// <remarks>
  /// The server keeps a level per tile and not a list of deaths. A pool is strongest where the body fell, so a
  /// death nobody here saw is read back from the peaks. Godot-free.
  /// </remarks>
  public sealed class ClientBloodStains
  {
    /// <summary>The most stains drawn on one spot, so a place where much is killed stays cheap to draw.</summary>
    public const int MostInOnePlace = 4;

    /// <summary>What counts as one spot, in tiles around a stain.</summary>
    private const int PlaceTiles = 2;

    private readonly Dictionary<ChunkKey, List<BloodStain>> _columns = new();
    private readonly List<ChunkKey> _emptied = new();

    /// <summary>The blood level of a tile, 0 where nothing is known.</summary>
    public delegate int LevelAt(long voxelX, long voxelY);

    /// <summary>Records a death seen here. The oldest blood on a crowded spot gives way.</summary>
    public void Spill(ChunkKey column, BloodStain stain)
    {
      var held = ListOf(column);
      held.RemoveAll(other => other.VoxelX == stain.VoxelX && other.VoxelY == stain.VoxelY);
      held.Add(stain);

      if (held.FindAll(other => other.IsWithin(PlaceTiles, stain.VoxelX, stain.VoxelY)).Count > MostInOnePlace)
      {
        held.RemoveAt(held.FindIndex(other => other.IsWithin(PlaceTiles, stain.VoxelX, stain.VoxelY)));
      }
    }

    /// <summary>
    /// Brings a column's stains in line with levels the server just sent: blood that is gone is dropped, and a
    /// peak without a stain near it gets one.
    /// </summary>
    public void Reconcile(ChunkKey column, int size, BloodRules rules, long nowSecond, LevelAt levelAt)
    {
      var held = ListOf(column);
      held.RemoveAll(stain => levelAt(stain.VoxelX, stain.VoxelY) <= 0);

      for (var y = (long)column.Y * size; y < (long)(column.Y + 1) * size; y++)
      {
        for (var x = (long)column.X * size; x < (long)(column.X + 1) * size; x++)
        {
          var level = levelAt(x, y);
          if (level < rules.VisibleThreshold || !IsPeak(x, y, level, levelAt) || HasStainNear(column, x, y))
          {
            continue;
          }

          var faded = (long)Math.Max(0, rules.SpillWeight - level) * rules.FadeSeconds / ClientColumnLevels.MaxLevel;
          held.Add(new BloodStain(x, y, BloodStain.UnknownHeight, nowSecond - faded));
        }
      }

      if (held.Count == 0)
      {
        _columns.Remove(column);
      }
    }

    /// <summary>
    /// Forgets what was read off the levels beside a column that was not known yet. A pool across the border
    /// has its peak over there, and what looked like one on this side was only its rim.
    /// </summary>
    public void ForgetGuessesBeside(ChunkKey arrived, ChunkKey neighbour, int size)
    {
      if (!_columns.TryGetValue(neighbour, out var held))
      {
        return;
      }

      var fromX = (long)arrived.X * size - PlaceTiles;
      var fromY = (long)arrived.Y * size - PlaceTiles;
      var across = size + 2 * PlaceTiles;

      held.RemoveAll(stain =>
        stain.NearZ == BloodStain.UnknownHeight &&
        stain.VoxelX >= fromX && stain.VoxelX < fromX + across &&
        stain.VoxelY >= fromY && stain.VoxelY < fromY + across);
    }

    public bool Drop(ChunkKey column) => _columns.Remove(column);

    public void Clear() => _columns.Clear();

    /// <summary>Drops blood that has faded.</summary>
    /// <returns>whether any had</returns>
    public bool Age(BloodRules rules, long nowSecond)
    {
      var dropped = false;
      _emptied.Clear();

      foreach (var (column, held) in _columns)
      {
        dropped |= held.RemoveAll(stain => AgeOf(stain, rules, nowSecond) >= 1.0) > 0;
        if (held.Count == 0)
        {
          _emptied.Add(column);
        }
      }

      foreach (var column in _emptied)
      {
        _columns.Remove(column);
      }

      return dropped;
    }

    public void ForEach(BloodRules rules, long nowSecond, Action<BloodStain, double> visit)
    {
      foreach (var held in _columns.Values)
      {
        foreach (var stain in held)
        {
          visit(stain, AgeOf(stain, rules, nowSecond));
        }
      }
    }

    /// <summary>How far a stain is through its life, which ends when its level falls below what is drawn.</summary>
    private static double AgeOf(BloodStain stain, BloodRules rules, long nowSecond)
    {
      var lifetime = (double)(rules.SpillWeight - rules.VisibleThreshold) * rules.FadeSeconds / ClientColumnLevels.MaxLevel;

      return Math.Clamp((nowSecond - stain.BornSecond) / Math.Max(lifetime, 1.0), 0.0, 1.0);
    }

    /// <summary>Whether no tile around is stronger. Of equal tiles side by side only the first counts.</summary>
    private static bool IsPeak(long voxelX, long voxelY, int level, LevelAt levelAt)
    {
      for (var dy = -1; dy <= 1; dy++)
      {
        for (var dx = -1; dx <= 1; dx++)
        {
          if (dx == 0 && dy == 0)
          {
            continue;
          }

          var beside = levelAt(voxelX + dx, voxelY + dy);
          if (beside > level || (beside == level && (dy < 0 || (dy == 0 && dx < 0))))
          {
            return false;
          }
        }
      }

      return true;
    }

    private bool HasStainNear(ChunkKey column, long voxelX, long voxelY)
    {
      for (var dy = -1; dy <= 1; dy++)
      {
        for (var dx = -1; dx <= 1; dx++)
        {
          if (_columns.TryGetValue(new ChunkKey(column.X + dx, column.Y + dy, 0), out var held) &&
              held.Exists(stain => stain.IsWithin(PlaceTiles, voxelX, voxelY)))
          {
            return true;
          }
        }
      }

      return false;
    }

    private List<BloodStain> ListOf(ChunkKey column)
    {
      if (!_columns.TryGetValue(column, out var held))
      {
        held = new List<BloodStain>();
        _columns[column] = held;
      }

      return held;
    }
  }
}
