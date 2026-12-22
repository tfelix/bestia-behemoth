using System.Collections.Generic;
using BestiaBehemothClient.Game.World.Mesh;
using Godot;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>Finds the highest ground over a tile, for marks the server keeps on a map without heights.</summary>
  public sealed class TopSurface
  {
    private readonly ClientChunkStore _store;
    private readonly ChunkWrap _wrap;
    private readonly List<int> _slabsTopDown = new();
    private ChunkKey _column;

    public TopSurface(ClientChunkStore store, ChunkWrap wrap)
    {
      _store = store;
      _wrap = wrap;
    }

    /// <summary>Chooses the column <see cref="TryCentreOf"/> answers for.</summary>
    public void Enter(ChunkKey column)
    {
      _column = column;
      _slabsTopDown.Clear();

      foreach (var key in _store.HeldKeys())
      {
        if (key.X == column.X && key.Y == column.Y)
        {
          _slabsTopDown.Add(key.Z);
        }
      }

      _slabsTopDown.Sort((a, b) => b.CompareTo(a));
    }

    /// <summary>The middle of a tile on the surface as it is drawn. False when no slab of it is held.</summary>
    public bool TryCentreOf(int localX, int localY, out Vector3 centre)
    {
      const float metres = (float)WorldLayout.VoxelSizeMetres;

      var voxelX = (long)_column.X * WorldLayout.ChunkSize + localX;
      var voxelY = (long)_column.Y * WorldLayout.ChunkSize + localY;

      foreach (var slab in _slabsTopDown)
      {
        var top = _store.Get(new ChunkKey(_column.X, _column.Y, slab))?.SurfaceHeightAt(localX, localY) ?? -1.0;
        if (top < 0.0)
        {
          continue;
        }

        var coarse = slab * (double)WorldLayout.ChunkHeight + top;
        var drawn = SurfaceProbe.ShapedSurfaceAt(
          _store, BlockAppearance.Current, _store.Shores, voxelX + 0.5, voxelY + 0.5, coarse,
          WorldLayout.ChunkSize, WorldLayout.ChunkHeight, _wrap);

        var height = double.IsNaN(drawn) ? coarse : drawn;
        centre = new Vector3((voxelX + 0.5f) * metres, (float)height * metres, (voxelY + 0.5f) * metres);

        return true;
      }

      centre = default;

      return false;
    }
  }
}
