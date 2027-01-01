using System;
using BestiaBehemothClient.Game.World;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  public class VoxelChunkTest
  {
    private const byte Granite = TerrainFixtures.Granite;

    [Fact]
    public void A_generated_chunk_is_valid()
    {
      TerrainFixtures.Rolling(0, 0).Validate();
    }

    /// <summary>Every place a voxel can have in a vector, and the ones left over behind the last whole vector.</summary>
    [Theory]
    [InlineData(100)]
    [InlineData(256)]
    public void One_bad_voxel_is_found_wherever_it_is_and_named(int height)
    {
      for (var bad = 0; bad < height; bad++)
      {
        var full = Column(height, Granite, 255);
        full.Occupancy[bad] = 0;
        Assert.Contains($"{bad}", Assert.ThrowsAny<Exception>(full.Validate).Message);

        var empty = Column(height, 0, 0);
        empty.Occupancy[bad] = 1;
        Assert.ThrowsAny<Exception>(empty.Validate);
      }
    }

    [Fact]
    public void Chunks_of_one_value_share_their_voxels()
    {
      var one = Decoded(1, Granite, 255);
      var other = Decoded(2, Granite, 255);
      var air = Decoded(3, 0, 0);

      Assert.Same(one.Blocks, other.Blocks);
      Assert.Same(one.Occupancy, other.Occupancy);
      Assert.NotSame(one.Blocks, air.Blocks);
      Assert.All(one.Blocks, id => Assert.Equal(Granite, id));
    }

    [Fact]
    public void An_edit_to_a_chunk_of_one_value_changes_no_other_chunk()
    {
      var edited = Decoded(1, Granite, 255);
      var other = Decoded(2, Granite, 255);

      edited.ApplyEdit(1000, 0, 0);
      edited.ApplyEdit(1001, Granite, 100);

      Assert.Equal(0, edited.Blocks[1000]);
      Assert.Equal(100, edited.Occupancy[1001]);
      Assert.Equal(Granite, edited.Blocks[999]);
      Assert.All(other.Blocks, id => Assert.Equal(Granite, id));
      Assert.All(other.Occupancy, fill => Assert.Equal(255, fill));
      Assert.All(Decoded(3, Granite, 255).Blocks, id => Assert.Equal(Granite, id));
    }

    [Fact]
    public void Editing_the_first_voxel_leaves_the_chunk_its_own_for_the_next_edit()
    {
      var edited = Decoded(1, Granite, 255);
      edited.ApplyEdit(0, 0, 0);
      var own = edited.Blocks;

      edited.ApplyEdit(1, 0, 0);

      Assert.Same(own, edited.Blocks);
      Assert.All(Decoded(2, 0, 0).Blocks, id => Assert.Equal(0, id));
    }

    private static VoxelChunk Column(int height, byte block, byte occupancy)
    {
      var chunk = new VoxelChunk(0, 0, 0, 1, height, new byte[height], new byte[height]);
      chunk.Blocks.AsSpan().Fill(block);
      chunk.Occupancy.AsSpan().Fill(occupancy);

      return chunk;
    }

    private static VoxelChunk Decoded(int chunkX, byte block, byte occupancy) =>
      RleCodec.Decode(chunkX, 0, 0, RleCodec.Encode(TerrainFixtures.Uniform(chunkX, 0, 0, block, occupancy)));
  }
}
