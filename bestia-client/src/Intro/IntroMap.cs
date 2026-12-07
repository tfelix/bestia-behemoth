using System;
using System.Collections.Generic;
using BestiaBehemothClient.Game.World;

namespace BestiaBehemothClient.Intro
{
  /// <summary>
  /// The intro's terrain: a flat meadow of 100 × 100 tiles in a bowl of mountains too steep to climb.
  /// </summary>
  /// <remarks>
  /// 5 × 5 chunks, so the whole map is exactly the view volume of <see cref="ViewRadiusChunks"/> around its middle
  /// chunk. Tiles are voxel columns of one metre; heights are in voxels above sea level.
  /// </remarks>
  public sealed class IntroMap
  {
    public const int ChunksAcross = 5;
    public const int ViewRadiusChunks = ChunksAcross / 2;
    public const int TilesAcross = ChunksAcross * WorldLayout.ChunkSize;

    public const int MeadowFirstTile = 30;
    public const int MeadowLastTile = MeadowFirstTile + 99;

    /// <summary>The meadow's surface. The top grass voxel is the one below it.</summary>
    public const int GroundZ = 20;

    public const int MiddleTile = (MeadowFirstTile + MeadowLastTile + 1) / 2;

    private const byte Stone = 7;
    private const byte Granite = 4;
    private const byte Dirt = 11;
    private const byte Grass = 13;

    private const int DirtDepth = 3;

    /// <summary>Granite above this, stone below: bands that read as strata on the cliffs.</summary>
    private const double GraniteFromZ = GroundZ + 18;

    /// <summary>
    /// The first ring of mountain stands this far above the meadow. Over twice <c>WalkRules.MaxStep</c>, so no
    /// step off the meadow is ever allowed, whatever the noise adds.
    /// </summary>
    private const double FootRise = 4.0;

    private const double RisePerTile = 1.8;
    private const double PeakNoise = 9.0;

    public ClientChunkStore Terrain { get; } = new();

    public IReadOnlyList<ChunkKey> Keys => _keys;

    private readonly List<ChunkKey> _keys = new();

    public static IntroMap Build()
    {
      var map = new IntroMap();

      for (var chunkY = 0; chunkY < ChunksAcross; chunkY++)
      for (var chunkX = 0; chunkX < ChunksAcross; chunkX++)
      {
        var key = new ChunkKey(chunkX, chunkY, 0);
        map._keys.Add(key);
        map.Terrain.Put(key, BuildChunk(chunkX, chunkY), 0);
      }

      return map;
    }

    public VoxelChunk ChunkAt(ChunkKey key) => Terrain.Get(key);

    public static bool IsMeadow(long tileX, long tileY) =>
      tileX is >= MeadowFirstTile and <= MeadowLastTile && tileY is >= MeadowFirstTile and <= MeadowLastTile;

    /// <summary>The surface of a column, in voxels. Continuous on the mountains, so their slopes mesh smooth.</summary>
    public static double SurfaceAt(int tileX, int tileY)
    {
      var outside = TilesOutsideMeadow(tileX, tileY);
      if (outside == 0)
      {
        return GroundZ;
      }

      // The noise grows with the height, so the foot of the wall stays an even line and the ridge does not.
      var ridge = PeakNoise * Math.Min(1.0, outside / 12.0) * ValueNoise(tileX / 9.0, tileY / 9.0);
      return GroundZ + FootRise + outside * RisePerTile + ridge;
    }

    private static int TilesOutsideMeadow(int tileX, int tileY)
    {
      var beyondX = Math.Max(MeadowFirstTile - tileX, tileX - MeadowLastTile);
      var beyondY = Math.Max(MeadowFirstTile - tileY, tileY - MeadowLastTile);
      return Math.Max(0, Math.Max(beyondX, beyondY));
    }

    private static VoxelChunk BuildChunk(int chunkX, int chunkY)
    {
      const int size = WorldLayout.ChunkSize;
      const int height = WorldLayout.ChunkHeight;

      var blocks = new byte[size * size * height];
      var occupancy = new byte[size * size * height];
      var chunk = new VoxelChunk(chunkX, chunkY, 0, size, height, blocks, occupancy);

      for (var localY = 0; localY < size; localY++)
      for (var localX = 0; localX < size; localX++)
      {
        var tileX = chunkX * size + localX;
        var tileY = chunkY * size + localY;
        FillColumn(chunk, localX, localY, SurfaceAt(tileX, tileY), IsMeadow(tileX, tileY));
      }

      return chunk;
    }

    private static void FillColumn(VoxelChunk chunk, int localX, int localY, double surface, bool isMeadow)
    {
      var fullVoxels = (int)Math.Floor(surface);
      var topFill = (byte)Math.Round((surface - fullVoxels) * 255.0);

      for (var z = 0; z < fullVoxels; z++)
      {
        chunk.ApplyEdit(chunk.Index(localX, localY, z), MaterialAt(z, fullVoxels, isMeadow), 255);
      }

      // A sliver too thin to store stays air rather than becoming a voxel of occupancy zero, which is not allowed.
      if (topFill > 0)
      {
        chunk.ApplyEdit(chunk.Index(localX, localY, fullVoxels), MaterialAt(fullVoxels, fullVoxels, isMeadow), topFill);
      }
    }

    private static byte MaterialAt(int z, int fullVoxels, bool isMeadow)
    {
      if (!isMeadow)
      {
        return z >= GraniteFromZ ? Granite : Stone;
      }

      if (z == fullVoxels - 1)
      {
        return Grass;
      }

      return z >= fullVoxels - 1 - DirtDepth ? Dirt : Stone;
    }

    /// <summary>Smooth noise in 0..1 from a hashed lattice, so the map is the same on every machine and run.</summary>
    private static double ValueNoise(double x, double y)
    {
      var x0 = (int)Math.Floor(x);
      var y0 = (int)Math.Floor(y);
      var fx = SmoothStep(x - x0);
      var fy = SmoothStep(y - y0);

      var top = Lerp(Lattice(x0, y0), Lattice(x0 + 1, y0), fx);
      var bottom = Lerp(Lattice(x0, y0 + 1), Lattice(x0 + 1, y0 + 1), fx);
      return Lerp(top, bottom, fy);
    }

    private static double Lattice(int x, int y)
    {
      var hash = unchecked((uint)(x * 374761393 + y * 668265263));
      hash = unchecked((hash ^ (hash >> 13)) * 1274126177u);
      hash ^= hash >> 16;
      return (hash & 0xFFFF) / 65535.0;
    }

    private static double SmoothStep(double t) => t * t * (3.0 - 2.0 * t);

    private static double Lerp(double a, double b, double t) => a + (b - a) * t;
  }
}
