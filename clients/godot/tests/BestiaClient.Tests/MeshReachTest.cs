using System;
using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Game.World.Mesh;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  /// <summary>Which chunks an edit has meshed again, against which meshes it really changed.</summary>
  public class MeshReachTest
  {
    private const int Size = TerrainFixtures.Size;
    private const int Height = TerrainFixtures.Height;

    private static readonly BlockAppearance Appearance = TerrainFixtures.Appearance();
    private static readonly ChunkKey Middle = new(0, 0, 0);

    [Fact]
    public void An_edit_in_the_middle_of_a_dry_chunk_reaches_no_neighbour()
    {
      var store = Store(Dry);

      Assert.Empty(Dig(store, 16, 16, 30));
    }

    [Fact]
    public void An_edit_at_the_east_edge_reaches_the_chunk_to_the_east()
    {
      var store = Store(Dry);

      Assert.Equal(new[] { new ChunkKey(1, 0, 0) }, Dig(store, Size - 1, 16, 30));
      Assert.Equal(new[] { new ChunkKey(1, 0, 0) }, Dig(store, Size - 2, 16, 30));
      Assert.Empty(Dig(store, Size - 3, 16, 30));
    }

    [Fact]
    public void An_edit_in_a_corner_reaches_all_three_chunks_that_meet_there()
    {
      var store = Store(Dry);

      Assert.Equal(
        new[] { new ChunkKey(-1, -1, 0), new ChunkKey(0, -1, 0), new ChunkKey(-1, 0, 0) },
        Dig(store, 0, 0, 30));
    }

    [Fact]
    public void An_edit_reaches_across_the_seam_of_a_wrapping_world()
    {
      var store = Store(Dry);
      var reach = store.ApplyEdits(Middle, new[] { new ChunkEditCodec.Edit(IndexOf(0, 16, 30), 0, 0) }, 2);

      Assert.Equal(new[] { new ChunkKey(3, 0, 0) }, reach.Around(Middle, new ChunkWrap(4, 4, true, true)));
    }

    [Fact]
    public void An_edit_at_the_floor_reaches_the_slab_below()
    {
      var store = Store(Dry);

      Assert.Equal(new[] { new ChunkKey(0, 0, -1) }, Dig(store, 16, 16, 0));
    }

    /// <summary>
    /// Digs and fills all over a chunk, and compares every mesh around it before and after. A mesh may be built again
    /// for nothing; one that changed must never be left out.
    /// </summary>
    [Theory]
    [InlineData("dry hills")]
    [InlineData("hills in water")]
    [InlineData("hills on a sea floor")]
    public void Every_mesh_that_an_edit_changes_is_in_its_reach(string scene)
    {
      Func<ChunkKey, VoxelChunk> build = scene switch
      {
        "dry hills" => Dry,
        "hills in water" => key => key.Z == 0 ? TerrainFixtures.Rolling(key.X, key.Y) : null,
        _ => key => key.Z switch
        {
          0 => TerrainFixtures.Rolling(key.X, key.Y, baseElevation: 20, waterLevel: 4),
          < 0 => TerrainFixtures.Uniform(key.X, key.Y, key.Z, TerrainFixtures.Granite, 255),
          _ => TerrainFixtures.Uniform(key.X, key.Y, key.Z, TerrainFixtures.Air, 0)
        }
      };

      var random = new Random(3);
      var changedNeighbours = 0;

      for (var round = 0; round < 40; round++)
      {
        var store = Store(build);
        var before = Meshes(store);

        // Half of them close to an edge, where it matters.
        int Along() => random.Next(4) switch
        {
          0 => random.Next(3),
          1 => Size - 1 - random.Next(3),
          _ => random.Next(Size)
        };

        var x = Along();
        var y = Along();
        var z = SurfaceOf(store.Get(Middle), x, y) + random.Next(-3, 2);
        var block = new[] { TerrainFixtures.Granite, TerrainFixtures.Water, TerrainFixtures.Air }[round % 3];

        var edits = new List<ChunkEditCodec.Edit>();
        for (var down = 0; down < 3; down++)
        {
          edits.Add(new ChunkEditCodec.Edit(IndexOf(x, y, Math.Max(0, z - down)), block, (byte)(block == 0 ? 0 : 255)));
        }

        var reach = store.ApplyEdits(Middle, edits, 2).Around(Middle, ChunkWrap.None).ToHashSet();
        foreach (var (key, digest) in Meshes(store))
        {
          if (digest == before[key])
          {
            continue;
          }

          changedNeighbours++;
          Assert.True(
            reach.Contains(key), $"round {round}: {block} at ({x}, {y}, {z}) changed {key}, which was not in reach");
        }
      }

      Assert.True(changedNeighbours > 10, $"only {changedNeighbours} neighbours changed; the test proves nothing");
    }

    [Fact]
    public void A_chunk_that_returns_at_another_revision_reaches_everything_around_it()
    {
      var store = Store(Dry);

      Assert.Equal(26, store.Put(Middle, Dry(Middle), 7).Around(Middle, ChunkWrap.None).Count());
    }

    [Fact]
    public void A_chunk_that_returns_unchanged_or_for_the_first_time_reaches_nothing()
    {
      var store = Store(Dry);

      Assert.Empty(store.Put(Middle, Dry(Middle), 1).Around(Middle, ChunkWrap.None));
      Assert.Empty(store.Put(new ChunkKey(5, 5, 0), TerrainFixtures.Rolling(5, 5), 3).Around(Middle, ChunkWrap.None));
    }

    private static VoxelChunk Dry(ChunkKey key) =>
      key.Z == 0 ? TerrainFixtures.Rolling(key.X, key.Y, waterLevel: 0) : null;

    /// <summary>The three by three by three chunks around <see cref="Middle"/>, all at revision one.</summary>
    private static ClientChunkStore Store(Func<ChunkKey, VoxelChunk> build)
    {
      var store = new ClientChunkStore(Appearance);
      foreach (var key in MeshReach.Everything.Around(Middle, ChunkWrap.None).Append(Middle))
      {
        var chunk = build(key);
        if (chunk != null)
        {
          store.Put(key, chunk, 1);
        }
      }

      return store;
    }

    private static ChunkKey[] Dig(ClientChunkStore store, int x, int y, int z) =>
      store.ApplyEdits(Middle, new[] { new ChunkEditCodec.Edit(IndexOf(x, y, z), 0, 0) }, 2)
        .Around(Middle, ChunkWrap.None).ToArray();

    /// <summary>Every held chunk's mesh but the middle one's.</summary>
    private static Dictionary<ChunkKey, string> Meshes(ClientChunkStore store) => store.HeldKeys()
      .Where(key => !key.Equals(Middle))
      .ToDictionary(key => key, key => MeshDigest.Of(SurfaceNets.Build(store, key, Appearance, 1.0f, ChunkWrap.None)));

    private static int SurfaceOf(VoxelChunk chunk, int x, int y)
    {
      var z = Height - 2;
      while (z > 3 && chunk.Blocks[IndexOf(x, y, z)] == 0)
      {
        z--;
      }

      return z;
    }

    private static int IndexOf(int x, int y, int z) => (y * Size + x) * Height + z;
  }
}
