using System;
using System.Threading;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>
  /// One shared array for all chunks whose blocks, or whose occupancies, are a single value throughout.
  /// </summary>
  /// <remarks>
  /// About half the arrays of a view are: a slab of sky, and the occupancy of solid rock. Each takes a quarter of a
  /// megabyte. A shared array is never written: <see cref="VoxelChunk.ApplyEdit"/> gives the chunk its own copy first.
  /// </remarks>
  public static class UniformVoxels
  {
    private const int Volume = WorldLayout.ChunkSize * WorldLayout.ChunkSize * WorldLayout.ChunkHeight;

    private static readonly byte[][] Shared = new byte[256][];

    /// <summary>An array of <paramref name="volume"/> times <paramref name="value"/>, not to be written.</summary>
    public static byte[] Of(byte value, int volume)
    {
      var held = volume == Volume ? Shared[value] : null;
      if (held != null)
      {
        return held;
      }

      var filled = new byte[volume];
      filled.AsSpan().Fill(value);
      if (volume != Volume)
      {
        return filled;
      }

      // Two decoders may both have filled a missing one. The first to get here wins, so all chunks agree on it.
      return Interlocked.CompareExchange(ref Shared[value], filled, null) ?? filled;
    }

    /// <summary>Whether other chunks may be reading the same array.</summary>
    public static bool IsShared(byte[] voxels) => voxels.Length > 0 && ReferenceEquals(voxels, Shared[voxels[0]]);
  }
}
