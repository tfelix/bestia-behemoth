using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.Threading;
using System.Threading.Tasks;
using BestiaBehemothClient.Game.World.Mesh;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>
  /// Chunk payloads on their way through the decoder, and the patches that arrived for each one meanwhile.
  /// </summary>
  /// <remarks>
  /// Decoding runs on worker threads and finishes in any order, while the server's messages for one chunk only make
  /// sense in the order they were sent. So a chunk has at most one payload here that counts, the newest, and a patch
  /// that arrives after it is kept with it, to be applied once that payload has landed. Everything but the decoding
  /// itself is main thread only.
  /// </remarks>
  public sealed class ChunkDecodeQueue<TPayload, TPatch>
  {
    /// <summary>One payload, and once it is taken, what came out of it.</summary>
    public sealed class Entry
    {
      internal Entry(ChunkKey key, TPayload payload)
      {
        Key = key;
        Payload = payload;
      }

      public ChunkKey Key { get; }

      public TPayload Payload { get; }

      public VoxelChunk Chunk { get; internal set; }

      public ChunkBands Bands { get; internal set; }

      /// <summary>Why it would not decode, or null if it did.</summary>
      public Exception Failure { get; internal set; }

      /// <summary>The patches that arrived after the payload, oldest first.</summary>
      public List<TPatch> Patches { get; } = new();

      /// <summary>Set on the main thread, read by the workers: a newer payload came, or the chunk was withdrawn.</summary>
      internal volatile bool IsDropped;
    }

    private readonly Func<TPayload, (VoxelChunk Chunk, ChunkBands Bands)> _decode;
    private readonly Action<Action> _run;

    private readonly Dictionary<ChunkKey, Entry> _newest = new();
    private readonly ConcurrentQueue<Entry> _queued = new();
    private readonly ConcurrentQueue<Entry> _decoded = new();
    private int _workers;

    /// <param name="decode">Turns a payload into a chunk. Called on a worker thread.</param>
    /// <param name="run">Runs a worker; the thread pool unless a test says otherwise.</param>
    public ChunkDecodeQueue(
      Func<TPayload, (VoxelChunk Chunk, ChunkBands Bands)> decode, Action<Action> run = null)
    {
      _decode = decode;
      _run = run ?? (worker => Task.Run(worker));
    }

    /// <summary>Payloads added and not taken yet, whatever stage they are at.</summary>
    public int Count => _newest.Count;

    /// <summary>Adds a payload. It replaces an older one of the same chunk, and the patches kept for that one.</summary>
    public void Add(ChunkKey key, TPayload payload)
    {
      Drop(key);

      var entry = new Entry(key, payload);
      _newest[key] = entry;
      _queued.Enqueue(entry);
    }

    /// <summary>
    /// Keeps a patch for a payload that has not landed yet. Returns false if there is none, and the patch is the
    /// caller's to apply now.
    /// </summary>
    public bool TryDefer(ChunkKey key, TPatch patch)
    {
      if (!_newest.TryGetValue(key, out var entry))
      {
        return false;
      }

      entry.Patches.Add(patch);
      return true;
    }

    /// <summary>Forgets a chunk that was withdrawn, wherever its payload is.</summary>
    public void Drop(ChunkKey key)
    {
      if (_newest.Remove(key, out var entry))
      {
        entry.IsDropped = true;
      }
    }

    public void Clear()
    {
      foreach (var entry in _newest.Values)
      {
        entry.IsDropped = true;
      }

      _newest.Clear();
    }

    /// <summary>Has up to <paramref name="workers"/> threads decode what is queued.</summary>
    public void Start(int workers)
    {
      while (!_queued.IsEmpty && Volatile.Read(ref _workers) < workers)
      {
        Interlocked.Increment(ref _workers);
        _run(DecodeQueued);
      }
    }

    /// <summary>Takes a payload that has been decoded or has failed to, or returns false if none is ready.</summary>
    public bool TryTake(out Entry entry)
    {
      while (_decoded.TryDequeue(out entry))
      {
        if (!entry.IsDropped)
        {
          _newest.Remove(entry.Key);
          return true;
        }
      }

      return false;
    }

    private void DecodeQueued()
    {
      try
      {
        while (_queued.TryDequeue(out var entry))
        {
          if (entry.IsDropped)
          {
            continue;
          }

          try
          {
            (entry.Chunk, entry.Bands) = _decode(entry.Payload);
          }
          catch (Exception ex)
          {
            entry.Failure = ex;
          }

          _decoded.Enqueue(entry);
        }
      }
      finally
      {
        Interlocked.Decrement(ref _workers);
      }
    }
  }
}
