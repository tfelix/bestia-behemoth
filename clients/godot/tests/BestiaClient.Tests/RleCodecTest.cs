using BestiaBehemothClient.Game.World;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  /// <summary>The encoder only exists for the intro's local zone, so all it has to do is satisfy the decoder.</summary>
  public class RleCodecTest
  {
    private const int Size = WorldLayout.ChunkSize;
    private const int Height = WorldLayout.ChunkHeight;
    private const int Volume = Size * Size * Height;

    [Fact]
    public void An_empty_chunk_round_trips()
    {
      AssertRoundTrips(Chunk((_, _, _) => (VoxelChunk.AirBlockId, 0)));
    }

    [Fact]
    public void A_full_chunk_round_trips()
    {
      AssertRoundTrips(Chunk((_, _, _) => (7, 255)));
    }

    /// <summary>Ids above 127 and runs longer than one varint byte both take the multi-byte path.</summary>
    [Fact]
    public void A_mixed_chunk_round_trips()
    {
      AssertRoundTrips(Chunk((x, y, z) =>
      {
        var ground = 20 + (x * 7 + y * 3) % 11;
        if (z > ground) return (VoxelChunk.AirBlockId, 0);
        if (z == ground) return (13, 40 + (x + y) % 200);
        return (z % 50 == 0 ? 130 : 7, 255);
      }));
    }

    [Fact]
    public void A_deflated_payload_inflates_to_the_same_bytes()
    {
      var raw = RleCodec.Encode(Chunk((_, _, z) => z < 20 ? (11, 255) : (VoxelChunk.AirBlockId, 0)));

      Assert.Equal(raw, RleCodec.Inflate(RleCodec.Deflate(raw)));
    }

    private static void AssertRoundTrips(VoxelChunk chunk)
    {
      var decoded = RleCodec.Decode(chunk.ChunkX, chunk.ChunkY, chunk.ChunkZ, RleCodec.Encode(chunk));

      Assert.Equal(chunk.Blocks, decoded.Blocks);
      Assert.Equal(chunk.Occupancy, decoded.Occupancy);
    }

    private static VoxelChunk Chunk(System.Func<int, int, int, (int Block, int Occupancy)> voxelAt)
    {
      var blocks = new byte[Volume];
      var occupancy = new byte[Volume];
      var chunk = new VoxelChunk(3, 4, 0, Size, Height, blocks, occupancy);

      for (var y = 0; y < Size; y++)
      for (var x = 0; x < Size; x++)
      for (var z = 0; z < Height; z++)
      {
        var (block, occ) = voxelAt(x, y, z);
        blocks[chunk.Index(x, y, z)] = (byte)block;
        occupancy[chunk.Index(x, y, z)] = (byte)occ;
      }

      return chunk;
    }
  }
}
