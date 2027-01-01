using System.Collections.Generic;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Game.World.Mesh;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  public class MeshQueueTest
  {
    private static readonly ChunkKey Here = new(0, 0, 0);
    private static readonly ChunkKey East = new(1, 0, 0);

    private readonly HashSet<ChunkKey> _awaited = new();
    private readonly MeshQueue _queue;

    public MeshQueueTest()
    {
      _queue = new MeshQueue(_awaited.Contains);
    }

    [Fact]
    public void A_chunk_with_nothing_on_its_way_around_it_starts_at_once()
    {
      _queue.AddWhenSettled(Here, 0.0, ChunkWrap.None);

      Assert.Equal(new[] { Here }, Started());
    }

    [Fact]
    public void A_chunk_waits_until_the_last_awaited_neighbour_has_landed()
    {
      var above = new ChunkKey(0, 0, 1);
      _awaited.Add(East);
      _awaited.Add(above);
      _queue.AddWhenSettled(Here, 0.0, ChunkWrap.None);

      Assert.Empty(Started());
      Assert.Equal(1, _queue.Count);

      Land(East);
      Assert.Empty(Started());

      Land(above);
      Assert.Equal(new[] { Here }, Started());
      Assert.Equal(0, _queue.Count);
    }

    [Fact]
    public void A_chunk_waits_for_its_neighbour_across_the_seam_of_a_wrapping_world()
    {
      var wrap = new ChunkWrap(4, 4, true, true);
      var west = new ChunkKey(3, 0, 0);
      _awaited.Add(west);
      _queue.AddWhenSettled(Here, 0.0, wrap);
      Assert.Empty(Started());

      _awaited.Remove(west);
      _queue.Settle(west, wrap);

      Assert.Equal(new[] { Here }, Started());
    }

    [Fact]
    public void A_neighbour_that_never_comes_holds_a_chunk_up_for_the_wait_and_no_longer()
    {
      _awaited.Add(East);
      _queue.AddWhenSettled(Here, 10.0, ChunkWrap.None);

      _queue.ReleaseOverdue(10.0 + MeshQueue.WaitSeconds - 0.01);
      Assert.Empty(Started());

      _queue.ReleaseOverdue(10.0 + MeshQueue.WaitSeconds);
      Assert.Equal(new[] { Here }, Started());
    }

    [Fact]
    public void Asking_again_does_not_extend_the_wait()
    {
      _awaited.Add(East);
      _queue.AddWhenSettled(Here, 0.0, ChunkWrap.None);
      _queue.AddWhenSettled(Here, 0.5, ChunkWrap.None);

      _queue.ReleaseOverdue(MeshQueue.WaitSeconds);

      Assert.Equal(new[] { Here }, Started());
    }

    [Fact]
    public void The_deadline_of_an_earlier_wait_does_not_cut_a_later_one_short()
    {
      _awaited.Add(East);
      _queue.AddWhenSettled(Here, 0.0, ChunkWrap.None);
      _queue.Forget(Here);
      _queue.AddWhenSettled(Here, 0.5, ChunkWrap.None);

      _queue.ReleaseOverdue(MeshQueue.WaitSeconds);
      Assert.Empty(Started());

      _queue.ReleaseOverdue(0.5 + MeshQueue.WaitSeconds);
      Assert.Equal(new[] { Here }, Started());
    }

    [Fact]
    public void An_edited_chunk_does_not_wait_and_is_started_once()
    {
      _awaited.Add(East);
      _queue.AddWhenSettled(Here, 0.0, ChunkWrap.None);
      _queue.Add(Here);
      _queue.Add(Here);

      Assert.Equal(new[] { Here }, Started());

      _queue.ReleaseOverdue(100.0);
      Assert.Empty(Started());
    }

    [Fact]
    public void An_older_mesh_of_a_chunk_is_refused_after_a_newer_one()
    {
      var older = Start(Here);
      var newer = Start(Here);

      Assert.True(_queue.Accept(newer));
      Assert.False(_queue.Accept(older));
    }

    [Fact]
    public void Meshes_that_finish_in_order_are_all_accepted()
    {
      var older = Start(Here);
      var newer = Start(Here);
      var other = Start(East);

      Assert.True(_queue.Accept(older));
      Assert.True(_queue.Accept(newer));
      Assert.True(_queue.Accept(other));
    }

    [Fact]
    public void A_mesh_started_before_the_view_was_reset_is_refused()
    {
      var before = Start(Here);
      _queue.Clear();
      var after = Start(Here);

      Assert.False(_queue.Accept(before));
      Assert.True(_queue.Accept(after));
    }

    private MeshJob Start(ChunkKey key)
    {
      _queue.Add(key);
      Assert.True(_queue.TryStart(out var job));

      return job;
    }

    private void Land(ChunkKey key)
    {
      _awaited.Remove(key);
      _queue.Settle(key, ChunkWrap.None);
    }

    private List<ChunkKey> Started()
    {
      var started = new List<ChunkKey>();
      while (_queue.TryStart(out var job))
      {
        started.Add(job.Key);
      }

      return started;
    }
  }
}
