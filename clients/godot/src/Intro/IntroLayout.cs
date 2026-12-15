using System;

namespace BestiaBehemothClient.Intro
{
  /// <summary>A rectangle of tiles, both corners included.</summary>
  public readonly record struct TileRect(int Left, int Top, int Right, int Bottom)
  {
    public int CentreX => (Left + Right) / 2;
    public int CentreY => (Top + Bottom) / 2;

    public bool Contains(long x, long y) => x >= Left && x <= Right && y >= Top && y <= Bottom;

    /// <summary>How far inside the rectangle a tile lies, in tiles; negative outside it.</summary>
    public long Inside(long x, long y) => Math.Min(Math.Min(x - Left, Right - x), Math.Min(y - Top, Bottom - y));
  }

  /// <summary>
  /// Where things are on the intro map, in tiles. North is small y, as on screen.
  /// </summary>
  /// <remarks>
  /// Three open areas joined by a T of paths, ten tiles wide: the home in the south-east, a forest in the south-west
  /// and the arena with the stone circle in the north. Their edges are uneven, so no area reads as a rectangle.
  /// Everything that is not open is cliff, except a canyon that winds north from the arena to the map's edge -
  /// boulders close its mouth, and its bends hide that it ends.
  /// </remarks>
  public static class IntroLayout
  {
    public static readonly TileRect Arena = new(68, 44, 187, 163);
    public static readonly TileRect NorthPath = new(123, 164, 132, 199);
    public static readonly TileRect WestPath = new(66, 200, 141, 209);
    public static readonly TileRect Forest = new(26, 182, 65, 229);
    public static readonly TileRect Home = new(142, 192, 231, 241);

    public static readonly TileRect Field = new(156, 228, 181, 237);

    public const int CircleCentreX = 127;
    public const int CircleCentreY = 103;
    public const double CircleRadius = 20.0;
    public const double SummoningRingRadius = 12.5;

    public const int PondCentreX = 206;
    public const int PondCentreY = 230;
    public const double PondRadiusX = 9.0;
    public const double PondRadiusY = 5.0;

    /// <summary>
    /// Five tiles across. Its bends step it a row sideways every few tiles, and each step puts a corner of the bank into
    /// the water; a narrower stream had the foam round those corners reach across it in bands.
    /// </summary>
    private const double StreamHalfWidth = 2.5;
    private const double StreamSwing = 3.0;

    private const double CanyonHalfWidth = 4.5;
    private const double CanyonSwing = 12.0;

    /// <summary>The boulders fill this many rows of the canyon, counted north from the arena's edge.</summary>
    public const int BoulderRows = 5;

    /// <summary>How far an area's edge strays from its rectangle: this far in, and twice as far out.</summary>
    private const double EdgeJitter = 2.0;

    /// <summary>
    /// How far open ground reaches past an area's rectangle, for the scree heaped at the cliff's foot: the rectangle is
    /// the ground to walk on, and the scree lies around it.
    /// </summary>
    private const int ScreeAllowance = 1;

    private static readonly TileRect[] OpenAreas = { Arena, NorthPath, WestPath, Forest, Home };

    /// <summary>Ground at meadow height rather than cliff.</summary>
    public static bool IsOpen(long x, long y)
    {
      if (IsInCanyon(x, y))
      {
        return true;
      }

      // Uneven only where the cliff meets an area: two open rectangles that touch stay joined.
      var jitter = EdgeJitter * (3.0 * IntroMap.ValueNoise(x / 8.0, y / 8.0) - 1.0);
      foreach (var area in OpenAreas)
      {
        if (area.Inside(x, y) + jitter + ScreeAllowance >= 0)
        {
          return true;
        }
      }

      return false;
    }

    /// <summary>Open ground the master may still not enter, because something stands on it.</summary>
    public static bool IsBlocked(long x, long y) => IsInCanyon(x, y);

    /// <summary>The canyon behind the boulders, from the arena's northern edge to the map's.</summary>
    public static bool IsInCanyon(long x, long y) =>
      y >= 0 && y < Arena.Top && Math.Abs(x + 0.5 - CanyonCentreX(y)) <= CanyonHalfWidth;

    /// <summary>The canyon leaves the arena straight north, then swings east and back west.</summary>
    public static double CanyonCentreX(double y)
    {
      var travelled = (Arena.Top - y) / Arena.Top;
      return (Arena.Left + Arena.Right + 1) / 2.0 + CanyonSwing * Math.Sin(travelled * Math.PI * 1.5);
    }

    public static bool IsInPond(double x, double y)
    {
      var dx = (x - PondCentreX) / PondRadiusX;
      var dy = (y - PondCentreY) / PondRadiusY;
      return dx * dx + dy * dy <= 1.0;
    }

    /// <summary>The stream runs east from the pond, through the cliff, off the map, in loose bends.</summary>
    public static bool IsInStream(long x, long y) =>
      x >= PondCentreX && !IsInPond(x, y) && Math.Abs(y + 0.5 - StreamCentreY(x)) <= StreamHalfWidth;

    public static double StreamCentreY(double x) =>
      PondCentreY + 0.5 + StreamSwing * Math.Sin((x - PondCentreX) / 8.0) * Math.Min(1.0, (x - PondCentreX) / 16.0);

    public static double DistanceToCircleCentre(long x, long y)
    {
      double dx = x - CircleCentreX;
      double dy = y - CircleCentreY;
      return Math.Sqrt(dx * dx + dy * dy);
    }
  }
}
