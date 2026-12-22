using System;
using Godot;

namespace BestiaBehemothClient.Game.World.Blood
{
  /// <summary>Which of the splat masks a stain is stamped from.</summary>
  public enum BloodMasks
  {
    Splashes,
    Round,
    Shreds
  }

  /// <summary>The numbers a stain is mixed from. <see cref="BloodLook"/> is where they are edited.</summary>
  public sealed record BloodRecipe
  {
    public double Size { get; init; }
    public double Spread { get; init; }
    public double Spray { get; init; }
    public int Layers { get; init; }
    public int Drops { get; init; }
    public BloodMasks Masks { get; init; }
    public double Soft { get; init; }
    public double Rim { get; init; }
    public double Core { get; init; }
    public double Opacity { get; init; }
    public double Gloss { get; init; }
    public Color Fresh { get; init; }
    public Color Dry { get; init; }
  }

  /// <summary>
  /// Mixes one blood stain from splat masks: the shape once, then the colour for each age.
  /// </summary>
  /// <remarks>
  /// The blood editor on the docs site runs the same steps in JavaScript (<c>static/js/blood-splat.js</c> in
  /// bestia-docs), so a look tuned there comes out the same here. <c>BloodSplatTest</c> pins both to the same
  /// numbers. Godot-free apart from <see cref="Color"/>, so it can run off the main thread.
  /// </remarks>
  public sealed class BloodSplat
  {
    /// <summary>The mask atlas: this many columns and rows of cells, each this many pixels across.</summary>
    public const int AtlasColumns = 4;

    public const int AtlasRows = 3;
    public const int AtlasCell = 128;

    /// <summary>How far from its edge a mask still knows the distance, as a share of the splat's width.</summary>
    private const double MaskReach = 24.0 / 208.0;

    private static readonly int[][] MaskCells = { new[] { 0, 1, 2, 4, 5 }, new[] { 6, 8, 3 }, new[] { 7, 9, 10, 11 } };

    private readonly BloodRecipe _recipe;
    private readonly byte[] _atlas;
    private readonly int _seed;
    private readonly double _metresPerPixel;

    private readonly float[] _cover;
    private readonly float[] _depth;
    private readonly float[] _rim;

    /// <param name="atlas">One byte per pixel, 128 on a splat's edge and more inside it.</param>
    /// <param name="pixels">How many pixels across the stain is drawn.</param>
    public BloodSplat(BloodRecipe recipe, byte[] atlas, int seed, int pixels)
    {
      const int AtlasBytes = AtlasColumns * AtlasRows * AtlasCell * AtlasCell;
      if (atlas.Length != AtlasBytes)
      {
        throw new ArgumentException($"the splat atlas holds {AtlasBytes} bytes, got {atlas.Length}");
      }

      _recipe = recipe;
      _atlas = atlas;
      _seed = seed;
      Pixels = pixels;
      ExtentMetres = ExtentOf(recipe);
      _metresPerPixel = ExtentMetres / pixels;

      _cover = new float[pixels * pixels];
      _depth = new float[pixels * pixels];
      _rim = new float[pixels * pixels];
      Array.Fill(_rim, 1.0f);

      Lay();
    }

    public int Pixels { get; }

    /// <summary>The side of the square of ground the stain is drawn on.</summary>
    public double ExtentMetres { get; }

    public static double ExtentOf(BloodRecipe recipe) => recipe.Size * (1.25 + 2.1 * recipe.Spread);

    /// <summary>
    /// The stain's colour as RGBA8.
    /// </summary>
    /// <param name="age">0 at the moment of death, 1 when the stain is gone.</param>
    public byte[] ColourAt(double age)
    {
      var colour = new byte[Pixels * Pixels * 4];
      var dried = DriedAt(age);
      var worn = Smooth(0.45, 1.0, age);

      for (var i = 0; i < _cover.Length; i++)
      {
        double deep = _depth[i];
        var grain = GrainAt(i);

        // Fresh blood darkens where it is deep, dried blood along its edge.
        var shade = _cover[i] <= 0.0f
          ? 1.0
          : (1.0 - _recipe.Core * 0.62 * deep * (1.0 - 0.5 * dried)) *
            (1.0 - _recipe.Rim * Math.Pow(_rim[i], 5.0) * Mix(0.35, 0.6, dried)) *
            (1.0 - 0.22 * dried * grain);

        var hold = grain * 0.55 + deep * 0.45 + 0.12 * (1.0 - worn);
        var alpha = _cover[i] *
          Mix(_recipe.Opacity * Mix(0.82, 1.0, deep), _recipe.Opacity * 0.85, dried) *
          Smooth(worn * 1.15 - 0.15, worn * 1.15 + 0.1, hold);

        colour[i * 4] = ToByte(Mix(_recipe.Fresh.R, _recipe.Dry.R, dried) * shade);
        colour[i * 4 + 1] = ToByte(Mix(_recipe.Fresh.G, _recipe.Dry.G, dried) * shade);
        colour[i * 4 + 2] = ToByte(Mix(_recipe.Fresh.B, _recipe.Dry.B, dried) * shade);
        colour[i * 4 + 3] = ToByte(alpha);
      }

      return colour;
    }

    /// <summary>Occlusion, roughness and metallic as RGB8. Fresh blood shines, most where it is deep.</summary>
    public byte[] SurfaceAt(double age)
    {
      var surface = new byte[Pixels * Pixels * 3];
      var matte = Math.Max(DriedAt(age), Smooth(0.02, 0.12, age) * 0.5);

      for (var i = 0; i < _cover.Length; i++)
      {
        surface[i * 3] = byte.MaxValue;
        surface[i * 3 + 1] = ToByte(Mix(1.0 - _recipe.Gloss * (0.55 + 0.4 * _depth[i]), 0.96, matte));
      }

      return surface;
    }

    private static double DriedAt(double age) => Smooth(0.04, 0.4, age);

    private void Lay()
    {
      var random = new Dice(unchecked((uint)(_seed * 7919 + 17)));
      var cells = MaskCells[(int)_recipe.Masks];
      var towards = random.Next() * Math.PI * 2.0;
      var size = _recipe.Size;

      int Cell() => cells[(int)(random.Next() * cells.Length)];

      (double X, double Y, double Angle) Aim(double distance, double wide)
      {
        var angle = random.Next() < _recipe.Spray
          ? towards + (random.Next() + random.Next() - 1.0) * wide
          : random.Next() * Math.PI * 2.0;

        return (Math.Cos(angle) * distance, Math.Sin(angle) * distance, angle);
      }

      Stamp(Cell(), 0.0, 0.0, size, towards + random.Next() * 0.6, 1.0 - 0.3 * _recipe.Spray);

      for (var i = 0; i < _recipe.Layers; i++)
      {
        var (x, y, _) = Aim(size * (0.25 + 0.4 * random.Next() * (1.0 + _recipe.Spread)), 1.1);
        Stamp(Cell(), x, y, size * (0.35 + 0.35 * random.Next()), random.Next() * 6.3, 1.0);
      }

      for (var i = 0; i < _recipe.Drops; i++)
      {
        var far = Math.Pow(random.Next(), 1.4);
        var (x, y, angle) = Aim(size * (0.42 + 0.1 * random.Next() + far * _recipe.Spread * 0.95), 0.8);
        Drop(
          x, y, size * (0.012 + 0.045 * Math.Pow(random.Next(), 2.2)) * (1.25 - 0.7 * far), angle,
          1.0 + random.Next() * (0.5 + 2.6 * far * (0.4 + _recipe.Spray)));
      }
    }

    private void Stamp(int cell, double centreX, double centreY, double size, double angle, double squash)
    {
      var cos = Math.Cos(angle);
      var sin = Math.Sin(angle);
      var soft = Math.Max(_metresPerPixel, _recipe.Soft * size * 0.06);

      ForPixelsWithin(centreX, centreY, size * 0.75, (at, dx, dy) =>
      {
        var u = (dx * cos + dy * sin) / size + 0.5;
        var v = (-dx * sin + dy * cos) / (size * squash) + 0.5;
        if (u < -0.1 || v < -0.1 || u > 1.1 || v > 1.1)
        {
          return;
        }

        Put(at, EdgeDistance(cell, u, v) * size, size * 0.1, soft);
      });
    }

    /// <summary>A flung drop, stretched along the way it flew and thin at the end it came from.</summary>
    private void Drop(double centreX, double centreY, double radius, double angle, double stretch)
    {
      var cos = Math.Cos(angle);
      var sin = Math.Sin(angle);

      ForPixelsWithin(centreX, centreY, radius * stretch * 1.3, (at, dx, dy) =>
      {
        var flown = dx * cos + dy * sin;
        var across = (-dx * sin + dy * cos) * (1.0 + 0.55 * Clamp(-flown / (radius * stretch)));
        var along = flown / stretch;

        Put(
          at, radius - Math.Sqrt(along * along + across * across), Math.Max(radius, 0.02),
          Math.Max(_metresPerPixel, radius * 0.15));
      });
    }

    private void ForPixelsWithin(double centreX, double centreY, double reach, Action<int, double, double> visit)
    {
      int First(double centre) => Math.Max(0, (int)((centre - reach) / _metresPerPixel + Pixels / 2.0));
      int Last(double centre) => Math.Min(Pixels - 1, (int)((centre + reach) / _metresPerPixel + Pixels / 2.0));

      for (var y = First(centreY); y <= Last(centreY); y++)
      {
        for (var x = First(centreX); x <= Last(centreX); x++)
        {
          visit(
            y * Pixels + x,
            (x + 0.5 - Pixels / 2.0) * _metresPerPixel - centreX,
            (y + 0.5 - Pixels / 2.0) * _metresPerPixel - centreY);
        }
      }
    }

    /// <param name="inside">Metres to the edge of what is being laid, positive inside it.</param>
    private void Put(int at, double inside, double thickness, double soft)
    {
      var cover = Smooth(-soft, soft, inside);
      if (cover <= 0.0)
      {
        return;
      }

      _cover[at] = Math.Max(_cover[at], (float)cover);
      _depth[at] = Math.Max(_depth[at], (float)Clamp(inside / thickness));

      // An edge in the middle of another pool is no edge, so the least rim wins.
      _rim[at] = Math.Min(_rim[at], (float)Clamp(1.0 - inside / thickness));
    }

    /// <summary>Distance to a mask's edge as a share of its width, positive inside, bilinearly sampled.</summary>
    private double EdgeDistance(int cell, double u, double v)
    {
      const int Row = AtlasCell * AtlasColumns;

      var x = Clamp((u * 208.0 + 24.0) / 256.0) * (AtlasCell - 1);
      var y = Clamp((v * 208.0 + 24.0) / 256.0) * (AtlasCell - 1);
      var left = Math.Min((int)x, AtlasCell - 2);
      var top = Math.Min((int)y, AtlasCell - 2);
      var at = (cell / AtlasColumns * AtlasCell + top) * Row + cell % AtlasColumns * AtlasCell + left;

      var value = Mix(
        Mix(_atlas[at], _atlas[at + 1], x - left),
        Mix(_atlas[at + Row], _atlas[at + Row + 1], x - left),
        y - top);

      return (value - 128.0) / 127.0 * MaskReach;
    }

    private double GrainAt(int index)
    {
      var scale = _metresPerPixel * 5.0;
      var x = index % Pixels * scale + _seed * 13;
      var y = index / Pixels * scale + _seed * 7;

      return Noise(x, y) * 0.6 + Noise(x * 3.1, y * 3.1) * 0.4;
    }

    private static double Noise(double x, double y)
    {
      var left = (int)Math.Floor(x);
      var top = (int)Math.Floor(y);
      var across = Smooth(0.0, 1.0, x - left);
      var down = Smooth(0.0, 1.0, y - top);

      return Mix(
        Mix(Hash(left, top), Hash(left + 1, top), across),
        Mix(Hash(left, top + 1), Hash(left + 1, top + 1), across),
        down);
    }

    private static double Hash(int x, int y)
    {
      unchecked
      {
        var mixed = (uint)(x * 374761393 + y * 668265263);
        mixed = (mixed ^ (mixed >> 13)) * 1274126177u;

        return (mixed ^ (mixed >> 16)) / 4294967296.0;
      }
    }

    private static byte ToByte(double value) => (byte)Math.Round(Clamp(value) * 255.0);

    private static double Clamp(double value) => Math.Clamp(value, 0.0, 1.0);

    private static double Mix(double from, double to, double share) => from + (to - from) * share;

    private static double Smooth(double from, double to, double value)
    {
      var share = Clamp((value - from) / (to - from));

      return share * share * (3.0 - 2.0 * share);
    }

    /// <summary>Xorshift, because the docs editor has to roll the same numbers.</summary>
    private sealed class Dice
    {
      private uint _state;

      internal Dice(uint seed)
      {
        _state = seed == 0 ? 1 : seed;
      }

      internal double Next()
      {
        _state ^= _state << 13;
        _state ^= _state >> 17;
        _state ^= _state << 5;

        return _state / 4294967296.0;
      }
    }
  }
}
