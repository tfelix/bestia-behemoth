using System;
using System.Collections.Generic;

namespace BestiaBehemothClient.Game.World.Mesh
{
  /// <summary>One run of the mesher over a chunk. A higher number started later, over newer voxels.</summary>
  public readonly record struct MeshJob(ChunkKey Key, long Number);

  /// <summary>
  /// Which chunks have to be meshed, when each may start, and which finished mesh is the newest of its chunk.
  /// </summary>
  /// <remarks>
  /// A chunk meshed before its neighbours arrive has to guess at its borders and is meshed again for each one that
  /// lands. So a chunk whose neighbours are announced waits for them, though never longer than
  /// <see cref="WaitSeconds"/>. Main thread only.
  /// </remarks>
  public sealed class MeshQueue
  {
    /// <summary>How long a chunk waits for neighbours the server has announced and not delivered.</summary>
    public const double WaitSeconds = 0.75;

    private readonly Func<ChunkKey, bool> _isAwaited;

    private readonly Queue<ChunkKey> _ready = new();
    private readonly HashSet<ChunkKey> _queued = new();

    /// <summary>Chunks waiting for a neighbour, and when each stops waiting.</summary>
    private readonly Dictionary<ChunkKey, double> _waiting = new();

    /// <summary>The deadlines in the order they pass. One that <see cref="_waiting"/> disagrees with is spent.</summary>
    private readonly Queue<(ChunkKey Key, double Deadline)> _deadlines = new();

    private readonly Dictionary<ChunkKey, long> _accepted = new();

    private long _started;
    private long _clearedAt;

    /// <param name="isAwaited">Whether a chunk is announced and has not arrived.</param>
    public MeshQueue(Func<ChunkKey, bool> isAwaited)
    {
      _isAwaited = isAwaited;
    }

    /// <summary>Chunks not started yet, the waiting ones included.</summary>
    public int Count => _ready.Count + _waiting.Count;

    /// <summary>Queues a chunk that must not wait: its voxels were edited, or the player stands in it.</summary>
    public void Add(ChunkKey key)
    {
      _waiting.Remove(key);

      if (_queued.Add(key))
      {
        _ready.Enqueue(key);
      }
    }

    /// <summary>Queues a chunk to be meshed once the neighbours on their way have landed.</summary>
    /// <param name="now">Seconds on any clock that <see cref="ReleaseOverdue"/> is also asked by.</param>
    public void AddWhenSettled(ChunkKey key, double now, ChunkWrap wrap)
    {
      if (_queued.Contains(key) || _waiting.ContainsKey(key))
      {
        return;
      }

      if (!AwaitsNeighbour(key, wrap))
      {
        Add(key);
        return;
      }

      var deadline = now + WaitSeconds;
      _waiting[key] = deadline;
      _deadlines.Enqueue((key, deadline));
    }

    /// <summary>Tells the chunks around <paramref name="key"/> that it has landed or is no longer coming.</summary>
    public void Settle(ChunkKey key, ChunkWrap wrap)
    {
      if (_waiting.Count == 0)
      {
        return;
      }

      foreach (var neighbour in MeshReach.Everything.Around(key, wrap))
      {
        if (_waiting.ContainsKey(neighbour) && !AwaitsNeighbour(neighbour, wrap))
        {
          Add(neighbour);
        }
      }
    }

    /// <summary>Lets every chunk start that has waited its full time.</summary>
    public void ReleaseOverdue(double now)
    {
      while (_deadlines.TryPeek(out var next) && next.Deadline <= now)
      {
        _deadlines.Dequeue();

        if (_waiting.TryGetValue(next.Key, out var deadline) && deadline == next.Deadline)
        {
          Add(next.Key);
        }
      }
    }

    /// <summary>Takes the next chunk to mesh, or returns false if none may start.</summary>
    public bool TryStart(out MeshJob job)
    {
      if (!_ready.TryDequeue(out var key))
      {
        job = default;
        return false;
      }

      _queued.Remove(key);
      job = new MeshJob(key, ++_started);

      return true;
    }

    /// <summary>
    /// Whether a finished job may be shown. False once a later job of the same chunk was, since two can run at once
    /// and finish in either order, and for every job started before the last <see cref="Clear"/>.
    /// </summary>
    public bool Accept(MeshJob job)
    {
      if (job.Number <= _clearedAt || (_accepted.TryGetValue(job.Key, out var newest) && newest > job.Number))
      {
        return false;
      }

      _accepted[job.Key] = job.Number;
      return true;
    }

    /// <summary>Drops a chunk that is no longer held.</summary>
    public void Forget(ChunkKey key)
    {
      _waiting.Remove(key);
      _accepted.Remove(key);
    }

    public void Clear()
    {
      _ready.Clear();
      _queued.Clear();
      _waiting.Clear();
      _deadlines.Clear();
      _accepted.Clear();
      _clearedAt = _started;
    }

    private bool AwaitsNeighbour(ChunkKey key, ChunkWrap wrap)
    {
      foreach (var neighbour in MeshReach.Everything.Around(key, wrap))
      {
        if (_isAwaited(neighbour))
        {
          return true;
        }
      }

      return false;
    }
  }
}
