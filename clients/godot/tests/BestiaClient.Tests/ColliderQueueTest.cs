using System.Collections.Generic;
using BestiaBehemothClient.Game.World;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  public class ColliderQueueTest
  {
    [Fact]
    public void The_nearest_chunk_is_handed_out_first()
    {
      var order = Drain(
        ChunkWrap.None, new ChunkKey(5, 5, 0),
        new ChunkKey(7, 5, 0), new ChunkKey(5, 5, 0), new ChunkKey(6, 6, 0), new ChunkKey(5, 4, 0));

      Assert.Equal(
        new[] { new ChunkKey(5, 5, 0), new ChunkKey(5, 4, 0), new ChunkKey(6, 6, 0), new ChunkKey(7, 5, 0) }, order);
    }

    [Fact]
    public void Of_one_column_the_slab_the_player_is_in_comes_first()
    {
      var order = Drain(
        ChunkWrap.None, new ChunkKey(0, 0, 1),
        new ChunkKey(0, 0, -1), new ChunkKey(0, 0, 0), new ChunkKey(0, 0, 1));

      Assert.Equal(new[] { new ChunkKey(0, 0, 1), new ChunkKey(0, 0, 0), new ChunkKey(0, 0, -1) }, order);
    }

    [Fact]
    public void The_distance_is_the_short_way_around_a_wrapping_world()
    {
      var order = Drain(
        new ChunkWrap(100, 100, true, true), new ChunkKey(0, 0, 0),
        new ChunkKey(3, 0, 0), new ChunkKey(98, 0, 0));

      Assert.Equal(new[] { new ChunkKey(98, 0, 0), new ChunkKey(3, 0, 0) }, order);
    }

    [Fact]
    public void A_removed_chunk_is_not_handed_out()
    {
      var queue = new ColliderQueue();
      queue.Add(new ChunkKey(1, 0, 0));
      queue.Remove(new ChunkKey(1, 0, 0));

      Assert.False(queue.TryTakeNearest(new ChunkKey(0, 0, 0), ChunkWrap.None, out _));
    }

    private static List<ChunkKey> Drain(ChunkWrap wrap, ChunkKey anchor, params ChunkKey[] keys)
    {
      var queue = new ColliderQueue();
      foreach (var key in keys)
      {
        queue.Add(key);
      }

      var order = new List<ChunkKey>();
      while (queue.TryTakeNearest(anchor, wrap, out var key))
      {
        order.Add(key);
      }

      return order;
    }
  }
}
