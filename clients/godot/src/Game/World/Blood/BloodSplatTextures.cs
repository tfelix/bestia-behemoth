using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using Godot;

namespace BestiaBehemothClient.Game.World.Blood
{
  /// <summary>
  /// The painted stains: a few shapes, each at a few ages, painted off the main thread when first needed.
  /// </summary>
  public sealed class BloodSplatTextures
  {
    /// <summary>Different shapes. Every stain is also turned its own way, so few are enough.</summary>
    public const int Shapes = 4;

    /// <summary>Ages a stain is painted at. It lasts for many hours, so nobody sees it step to the next.</summary>
    public const int Ages = 10;

    private const int Pixels = 512;

    private const string AtlasPath = "res://Game/World/Blood/splat_masks.png";

    private readonly Dictionary<(int Shape, int Age), Task<Images>> _painting = new();
    private readonly Dictionary<(int Shape, int Age), Painted> _painted = new();
    private readonly Lazy<BloodSplat>[] _shapes = new Lazy<BloodSplat>[Shapes];

    private readonly record struct Images(Image Colour, Image Surface);

    /// <param name="Surface">Occlusion, roughness and metallic.</param>
    public sealed record Painted(Texture2D Colour, Texture2D Surface);

    public BloodSplatTextures(BloodLook look)
    {
      var recipe = look.ToRecipe();
      var atlas = LoadMasks();

      for (var shape = 0; shape < Shapes; shape++)
      {
        var seed = shape + 1;
        _shapes[shape] = new Lazy<BloodSplat>(() => new BloodSplat(recipe, atlas, seed, Pixels));
      }

      ExtentMetres = (float)BloodSplat.ExtentOf(recipe);
    }

    /// <summary>The splat masks as <see cref="BloodSplat"/> reads them.</summary>
    public static byte[] LoadMasks()
    {
      var masks = GD.Load<Texture2D>(AtlasPath).GetImage();
      masks.Convert(Image.Format.L8);

      return masks.GetData();
    }

    /// <summary>The side of the square of ground every stain is painted for.</summary>
    public float ExtentMetres { get; }

    /// <summary>The textures for a stain, or null while they are being painted.</summary>
    /// <param name="age">An index below <see cref="Ages"/>.</param>
    public Painted Get(int shape, int age)
    {
      var key = (shape, age);
      if (_painted.TryGetValue(key, out var painted))
      {
        return painted;
      }

      if (!_painting.TryGetValue(key, out var painting))
      {
        _painting[key] = Task.Run(() => Paint(_shapes[shape].Value, age / (double)Ages));

        return null;
      }

      if (!painting.IsCompleted)
      {
        return null;
      }

      var images = painting.GetAwaiter().GetResult();
      painted = new Painted(ImageTexture.CreateFromImage(images.Colour), ImageTexture.CreateFromImage(images.Surface));
      _painted[key] = painted;
      _painting.Remove(key);

      return painted;
    }

    /// <summary>Lets go of every texture not named, so ages long past do not pile up in video memory.</summary>
    public void KeepOnly(IEnumerable<(int Shape, int Age)> shown)
    {
      var kept = shown.ToHashSet();
      foreach (var key in _painted.Keys.Where(key => !kept.Contains(key)).ToList())
      {
        _painted.Remove(key);
      }
    }

    private static Images Paint(BloodSplat splat, double age)
    {
      var colour = Image.CreateFromData(Pixels, Pixels, false, Image.Format.Rgba8, splat.ColourAt(age));
      var surface = Image.CreateFromData(Pixels, Pixels, false, Image.Format.Rgb8, splat.SurfaceAt(age));
      colour.GenerateMipmaps();
      surface.GenerateMipmaps();

      return new Images(colour, surface);
    }
  }
}
