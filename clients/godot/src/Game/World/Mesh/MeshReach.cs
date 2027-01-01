using System.Collections.Generic;

namespace BestiaBehemothClient.Game.World.Mesh
{
  /// <summary>
  /// Which chunks around an edited one are meshed from the voxels that changed, and so have to be meshed again.
  /// </summary>
  /// <remarks>
  /// A chunk's mesh reads past its own edges: the apron of <see cref="TerrainPatch"/>, and with water around, the
  /// columns <see cref="ShoreField"/> looks for a shore in. A set of flags over the 3x3x3 block of chunks, so
  /// collecting it over a patch of a few hundred edits allocates nothing.
  /// </remarks>
  public readonly struct MeshReach
  {
    private readonly int _around;

    private MeshReach(int around)
    {
      _around = around;
    }

    /// <summary>Nothing beyond the edited chunk itself.</summary>
    public static readonly MeshReach None = default;

    /// <summary>All 26 chunks around, for a chunk that was replaced rather than edited.</summary>
    public static readonly MeshReach Everything = new((1 << 27) - 1);

    /// <summary>
    /// This reach widened by the chunks that read the voxel at <paramref name="index"/>.
    /// </summary>
    /// <param name="shore">Whether the edit can move a shoreline, which is read from much further away.</param>
    public MeshReach With(int index, int size, int height, bool shore)
    {
      var column = index / height;
      var x = column % size;
      var y = column / size;
      var z = index % height;

      // The apron below a chunk's low edge is what it reads of the neighbour on that side, which sees it as the
      // cells at its own high edge.
      var fromBeyondHigh = shore ? ShoreField.ClassMargin : TerrainPatch.ApronLow;
      var fromBeyondLow = shore ? ShoreField.ClassMargin : TerrainPatch.ApronHigh;

      var around = _around;
      for (var dz = -1; dz <= 1; dz++)
      {
        if (!shore && !Reaches(dz, z, height, TerrainPatch.ApronHigh, TerrainPatch.ApronLow))
        {
          continue;
        }

        for (var dy = -1; dy <= 1; dy++)
        {
          if (!Reaches(dy, y, size, fromBeyondLow, fromBeyondHigh))
          {
            continue;
          }

          for (var dx = -1; dx <= 1; dx++)
          {
            if (Reaches(dx, x, size, fromBeyondLow, fromBeyondHigh))
            {
              around |= 1 << Bit(dx, dy, dz);
            }
          }
        }
      }

      return new MeshReach(around);
    }

    /// <summary>The chunks of this reach around <paramref name="key"/>, without that chunk itself.</summary>
    public IEnumerable<ChunkKey> Around(ChunkKey key, ChunkWrap wrap)
    {
      for (var dz = -1; dz <= 1; dz++)
      {
        for (var dy = -1; dy <= 1; dy++)
        {
          for (var dx = -1; dx <= 1; dx++)
          {
            if ((dx != 0 || dy != 0 || dz != 0) && (_around & (1 << Bit(dx, dy, dz))) != 0)
            {
              yield return wrap.Normalise(new ChunkKey(key.X + dx, key.Y + dy, key.Z + dz));
            }
          }
        }
      }
    }

    private static bool Reaches(int direction, int at, int extent, int beyondLow, int beyondHigh) => direction switch
    {
      < 0 => at < beyondLow,
      > 0 => at >= extent - beyondHigh,
      _ => true
    };

    private static int Bit(int dx, int dy, int dz) => (dz + 1) * 9 + (dy + 1) * 3 + dx + 1;
  }
}
