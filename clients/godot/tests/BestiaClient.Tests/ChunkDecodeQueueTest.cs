using System;
using System.Collections.Generic;
using System.IO;
using System.Threading;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Game.World.Mesh;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  /// <summary>Payloads are strings here, decoded into a chunk whose x is the length of the string.</summary>
  public class ChunkDecodeQueueTest
  {
    private static readonly ChunkKey Key = new(1, 2, 0);

    /// <summary>Workers that were asked for and have not run yet, so a test says when decoding happens.</summary>
    private readonly List<Action> _workers = new();

    private readonly List<string> _decoded = new();
    private readonly ChunkDecodeQueue<string, int> _queue;

    public ChunkDecodeQueueTest()
    {
      _queue = new ChunkDecodeQueue<string, int>(Decode, _workers.Add);
    }

    [Fact]
    public void A_patch_that_arrives_before_the_chunk_has_landed_is_kept_with_it()
    {
      _queue.Add(Key, "a");
      Assert.True(_queue.TryDefer(Key, 1));

      Run();
      Assert.True(_queue.TryDefer(Key, 2));

      Assert.True(_queue.TryTake(out var entry));
      Assert.Equal(new[] { 1, 2 }, entry.Patches);
      Assert.Equal(1, entry.Chunk.ChunkX);
      Assert.Null(entry.Failure);
    }

    [Fact]
    public void A_patch_for_a_chunk_that_has_landed_is_not_kept()
    {
      _queue.Add(Key, "a");
      Run();
      Assert.True(_queue.TryTake(out _));

      Assert.False(_queue.TryDefer(Key, 1));
      Assert.Equal(0, _queue.Count);
    }

    [Fact]
    public void A_newer_payload_takes_the_place_of_an_older_one_and_of_its_patches()
    {
      _queue.Add(Key, "a");
      _queue.TryDefer(Key, 1);
      Run();
      _queue.Add(Key, "bb");
      Run();

      Assert.True(_queue.TryTake(out var entry));
      Assert.Equal("bb", entry.Payload);
      Assert.Empty(entry.Patches);
      Assert.False(_queue.TryTake(out _));
    }

    [Fact]
    public void A_withdrawn_chunk_is_neither_decoded_nor_handed_out()
    {
      _queue.Add(Key, "a");
      _queue.Drop(Key);
      Run();

      Assert.Empty(_decoded);
      Assert.False(_queue.TryTake(out _));
      Assert.Equal(0, _queue.Count);
    }

    [Fact]
    public void Nothing_from_before_a_reset_is_handed_out()
    {
      _queue.Add(Key, "a");
      Run();
      _queue.Clear();

      Assert.False(_queue.TryTake(out _));
      Assert.False(_queue.TryDefer(Key, 1));
    }

    [Fact]
    public void A_payload_that_will_not_decode_comes_back_with_the_reason_and_does_not_stop_the_next()
    {
      _queue.Add(Key, "bad");
      _queue.Add(new ChunkKey(3, 3, 0), "a");
      Run();

      Assert.True(_queue.TryTake(out var bad));
      Assert.IsType<InvalidDataException>(bad.Failure);
      Assert.Null(bad.Chunk);
      Assert.True(_queue.TryTake(out var good));
      Assert.Null(good.Failure);
    }

    [Fact]
    public void No_more_workers_are_started_than_asked_for()
    {
      _queue.Add(Key, "a");
      _queue.Start(2);
      _queue.Start(2);
      Assert.Equal(2, _workers.Count);

      Run();
      _queue.Start(2);
      Assert.Empty(_workers);
    }

    [Fact]
    public void Everything_added_is_decoded_on_the_thread_pool()
    {
      var queue = new ChunkDecodeQueue<string, int>(payload => (Chunk(payload), null));
      for (var x = 0; x < 200; x++)
      {
        queue.Add(new ChunkKey(x, 0, 0), new string('a', x));
        queue.Start(3);
      }

      var taken = new HashSet<ChunkKey>();
      Assert.True(SpinWait.SpinUntil(() =>
      {
        queue.Start(3);
        while (queue.TryTake(out var entry))
        {
          Assert.Equal(entry.Key.X, entry.Chunk.ChunkX);
          Assert.True(taken.Add(entry.Key));
        }

        return queue.Count == 0;
      }, TimeSpan.FromSeconds(30)));

      Assert.Equal(200, taken.Count);
    }

    private void Run()
    {
      _queue.Start(1);
      foreach (var worker in _workers)
      {
        worker();
      }

      _workers.Clear();
    }

    private (VoxelChunk, ChunkBands) Decode(string payload)
    {
      if (payload == "bad")
      {
        throw new InvalidDataException("bad");
      }

      _decoded.Add(payload);
      return (Chunk(payload), null);
    }

    private static VoxelChunk Chunk(string payload) => new(payload.Length, 0, 0, 1, 1, new byte[1], new byte[1]);
  }
}
