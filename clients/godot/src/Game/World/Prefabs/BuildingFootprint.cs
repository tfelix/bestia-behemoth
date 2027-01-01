using System;
using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Bnet.Message.Map;
using BestiaBehemothClient.Game.World.Mesh;

namespace BestiaBehemothClient.Game.World.Prefabs
{
  /// <summary>
  /// The ground one building covers and how high it stands, so that it can be opened from above without its neighbours.
  /// </summary>
  /// <remarks>Coordinates are the server's voxels, x and y across and z up. A voxel is a metre.</remarks>
  public sealed class BuildingFootprint
  {
    /// <summary>Cells along a side of the <see cref="Mask"/>: <c>CUTAWAY_CELLS</c> of building_cutaway.gdshaderinc.</summary>
    public const int MaskSize = 128;

    /// <summary>A storey is three voxels: three metres of wall, and the next one stands on them.</summary>
    public const int StoreyHeight = 3;

    /// <summary>The next storey shows from half-way up the stairs.</summary>
    private const float HalfStorey = StoreyHeight / 2f;

    /// <summary>How far over and under someone's feet a loose building is looked for: four storeys.</summary>
    private const int FloodReach = 4 * StoreyHeight;

    private readonly HashSet<(long X, long Y)> _columns;

    private BuildingFootprint(HashSet<(long X, long Y)> columns, long floor, long top, float ridge)
    {
      _columns = columns;
      Floor = floor;
      Top = top;
      Ridge = ridge;
      MaskX = (columns.Min(c => c.X) + columns.Max(c => c.X) + 1 - MaskSize) / 2;
      MaskY = (columns.Min(c => c.Y) + columns.Max(c => c.Y) + 1 - MaskSize) / 2;
    }

    /// <summary>The voxel the lowest storey stands in.</summary>
    public long Floor { get; }

    /// <summary>The voxel of the highest roof or floor piece.</summary>
    public long Top { get; }

    /// <summary>Nothing of the building is drawn higher than this.</summary>
    public float Ridge { get; }

    /// <summary>The cell the <see cref="Mask"/> begins at.</summary>
    public long MaskX { get; }

    /// <inheritdoc cref="MaskX"/>
    public long MaskY { get; }

    public static BuildingFootprint Of(PrefabCatalogue.Prefab prefab, ChunkStructuresSMSG.PrefabPlacement placement)
    {
      var columns = new HashSet<(long, long)>();
      foreach (var wing in PrefabCatalogue.WingsOf(prefab, placement.OriginX, placement.OriginY, placement.Turns))
      {
        for (var x = wing.MinX; x < wing.MinX + wing.SizeX; x++)
        {
          for (var y = wing.MinY; y < wing.MinY + wing.SizeY; y++)
          {
            columns.Add((x, y));
          }
        }
      }

      var top = placement.FloorZ + prefab.Storeys * StoreyHeight;
      var roofs = PrefabCatalogue.RoofsOf(prefab, placement.OriginX, placement.OriginY, placement.FloorZ, placement.Turns);
      var ridge = roofs.Select(PitchedRoof.RidgeOf).Append(top + 1f).Max();

      return new BuildingFootprint(columns, placement.FloorZ, top, ridge);
    }

    /// <summary>
    /// A building without a prefab: everything under the floors and roofs that join on to the one over (x, y), or null
    /// where nothing is over it.
    /// </summary>
    /// <param name="feet">The voxel the feet of someone in the building are in.</param>
    /// <param name="isOthers">Whether a column belongs to another building, which this one may touch.</param>
    public static BuildingFootprint Around(StructureCells cells, long x, long y, long feet, Func<long, long, bool> isOthers)
    {
      var columns = new HashSet<(long X, long Y)>();
      var floor = feet;
      var top = long.MinValue;
      var open = new Queue<(long X, long Y)>();
      open.Enqueue((x, y));

      while (open.TryDequeue(out var at))
      {
        var isInReach = Math.Abs(at.X - x) < MaskSize / 4 && Math.Abs(at.Y - y) < MaskSize / 4;
        if (!isInReach || columns.Contains(at) || isOthers(at.X, at.Y) || HighestOver(cells, at, feet) is not { } roof)
        {
          continue;
        }

        columns.Add(at);
        top = Math.Max(top, roof);
        floor = Math.Min(floor, LowestUnder(cells, at, feet));
        open.Enqueue((at.X + 1, at.Y));
        open.Enqueue((at.X - 1, at.Y));
        open.Enqueue((at.X, at.Y + 1));
        open.Enqueue((at.X, at.Y - 1));
      }

      return columns.Count == 0 ? null : new BuildingFootprint(columns, floor, top, top + 1f);
    }

    public bool Contains(long x, long y) => _columns.Contains((x, y));

    /// <summary>Whether someone with their feet in this voxel is in the building rather than beside it or on its roof.</summary>
    public bool Covers(long x, long y, long feet) => Contains(x, y) && feet + StructureCells.HeadClearance <= Top;

    /// <summary>Whether this is the same building, perhaps built on since.</summary>
    public bool SharesGroundWith(BuildingFootprint other) => ReferenceEquals(this, other) || _columns.Overlaps(other._columns);

    /// <summary>What stands higher than this is over the storey of someone whose feet are at <paramref name="feet"/>.</summary>
    public float CutHeightOver(float feet)
    {
      var storey = Math.Max(0, (int)Math.Floor((feet - Floor + HalfStorey) / StoreyHeight));

      return Floor + storey * StoreyHeight + HalfStorey;
    }

    /// <summary>Where the walls end that <see cref="CutHeightOver"/> leaves standing.</summary>
    public static float WallTopOf(float cutHeight) => cutHeight + HalfStorey;

    /// <summary>A byte for each cell, row by row along y: 255 where the building stands.</summary>
    public byte[] Mask()
    {
      var mask = new byte[MaskSize * MaskSize];
      foreach (var (x, y) in _columns)
      {
        mask[(y - MaskY) * MaskSize + (x - MaskX)] = byte.MaxValue;
      }

      return mask;
    }

    private static long? HighestOver(StructureCells cells, (long X, long Y) at, long feet)
    {
      for (var z = feet + FloodReach; z >= feet + StructureCells.HeadClearance; z--)
      {
        if (cells.FillAt(at.X, at.Y, z) > 0)
        {
          return z;
        }
      }

      return null;
    }

    private static long LowestUnder(StructureCells cells, (long X, long Y) at, long feet)
    {
      for (var z = feet - FloodReach; z < feet; z++)
      {
        if (cells.IsBuilt(at.X, at.Y, z))
        {
          return z;
        }
      }

      return feet;
    }
  }
}
