using System;
using System.Collections.Generic;

namespace BestiaBehemothClient.Game.World.Mesh
{
  /// <summary>
  /// What a click on a building means: the floor under the pointer, or for a flight of stairs its other end.
  /// </summary>
  /// <remarks>
  /// The pieces have no collider, so the pointer's ray goes through them to the terrain. This finds what it passed on
  /// the way. Coordinates are the server's, in voxels: x and y across, z up.
  /// </remarks>
  public static class StructurePointer
  {
    /// <summary>A floor to walk to: its column and the height of its surface.</summary>
    public readonly record struct Spot(long X, long Y, double Z);

    /// <summary>Half a storey: whoever stands lower than this above the foot of the stairs is on their way up.</summary>
    private const double HalfFlight = 1.5;

    /// <summary>A landing upstairs lies on the three metres the stairs rise, and one downstairs no higher than their first step.</summary>
    private const double FlightRise = 3.0;
    private const double FirstStep = 0.5;

    private static readonly (int X, int Y)[] Straight = { (1, 0), (-1, 0), (0, 1), (0, -1) };

    /// <summary>
    /// The first built floor or step a ray meets within <paramref name="maxDistance"/>, or null. Walls do not stop it, as
    /// they do not stop a click on the ground.
    /// </summary>
    /// <param name="isCutAway">Whether a piece, by its column and the lowest voxel it fills, is not drawn for now.</param>
    public static Spot? FloorOnRay(
      StructureCells cells, double fromX, double fromY, double fromZ, double dirX, double dirY, double dirZ,
      double maxDistance, Func<long, long, long, bool> isCutAway)
    {
      long x = (long)Math.Floor(fromX), y = (long)Math.Floor(fromY), z = (long)Math.Floor(fromZ);
      double nextX = Boundary(fromX, dirX, x), nextY = Boundary(fromY, dirY, y), nextZ = Boundary(fromZ, dirZ, z);

      var entered = 0.0;
      while (entered <= maxDistance)
      {
        var left = Math.Min(nextX, Math.Min(nextY, nextZ));
        var fill = cells.FillAt(x, y, z);
        // The ray only goes down through a cell, so it is lowest where it leaves.
        if (fill > 0 && fromZ + dirZ * Math.Min(left, maxDistance) <= z + fill / 255.0 &&
            !isCutAway(x, y, cells.BaseOf(x, y, z)))
        {
          return new Spot(x, y, TopOf(cells, x, y, z));
        }

        if (nextX <= nextY && nextX <= nextZ)
        {
          x += Math.Sign(dirX);
          nextX += Math.Abs(1.0 / dirX);
        }
        else if (nextY <= nextZ)
        {
          y += Math.Sign(dirY);
          nextY += Math.Abs(1.0 / dirY);
        }
        else
        {
          z += Math.Sign(dirZ);
          nextZ += Math.Abs(1.0 / dirZ);
        }

        entered = left;
      }

      return null;
    }

    /// <summary>
    /// Where a click on the stairs at <paramref name="step"/> leads somebody standing at <paramref name="walkerZ"/>: to the
    /// landing upstairs from below, to the one downstairs from above. Null when it is no step, or the stairs end in the air.
    /// </summary>
    public static Spot? OtherEndOfStairs(
      IChunkSource source, ChunkWrap wrap, int chunkSize, int chunkHeight, StructureCells cells, Spot step, double walkerZ)
    {
      var foot = cells.StairsFootAt(step.X, step.Y, CellUnder(step.Z));
      if (foot == null)
      {
        return null;
      }

      var goesUp = walkerZ < foot.Value + HalfFlight;
      var visited = new HashSet<(long, long)> { (step.X, step.Y) };
      var open = new Queue<Spot>();
      open.Enqueue(step);

      // Flights side by side are one staircase: the way off it may lead over the one next to it.
      while (open.Count > 0)
      {
        var at = open.Dequeue();
        foreach (var (dx, dy) in Straight)
        {
          var (x, y) = (at.X + dx, at.Y + dy);
          if (visited.Contains((x, y)) ||
              WalkRules.Check(source, wrap, chunkSize, chunkHeight, at.X, at.Y, at.Z, x, y, out var landing, cells) != WalkRules.Step.Allowed)
          {
            continue;
          }

          var next = new Spot(x, y, landing);
          if (cells.StairsFootAt(x, y, CellUnder(landing)) != null)
          {
            visited.Add((x, y));
            open.Enqueue(next);
          }
          else if (goesUp ? landing > foot.Value + FlightRise : landing < foot.Value + FirstStep)
          {
            return next;
          }
        }
      }

      return null;
    }

    /// <summary>The cell whose filling ends at <paramref name="surface"/>.</summary>
    private static long CellUnder(double surface) => (long)Math.Ceiling(surface) - 1;

    private static double TopOf(StructureCells cells, long x, long y, long z)
    {
      while (cells.FillAt(x, y, z) == 255 && cells.FillAt(x, y, z + 1) > 0)
      {
        z++;
      }

      return z + cells.FillAt(x, y, z) / 255.0;
    }

    /// <summary>Ray distance to the first border along one axis.</summary>
    private static double Boundary(double from, double dir, long cell)
    {
      if (dir > 0)
      {
        return (cell + 1 - from) / dir;
      }

      return dir < 0 ? (cell - from) / dir : double.PositiveInfinity;
    }
  }
}
