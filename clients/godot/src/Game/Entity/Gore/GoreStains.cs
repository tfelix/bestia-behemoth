using System;
using System.Collections.Generic;
using System.Threading.Tasks;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Game.World.Blood;
using Godot;

namespace BestiaBehemothClient.Game.Entity.Gore
{
  /// <summary>
  /// The stains of a body that came apart. Only this client knows of them, and they are gone after a few seconds;
  /// the blood that stays is <see cref="BloodStains"/>.
  /// </summary>
  /// <remarks>
  /// Painted white once for each set of masks and tinted by the decal, so a colour costs no texture.
  /// </remarks>
  public sealed partial class GoreStains : Node3D
  {
    /// <summary>The most decals at once. The oldest give way.</summary>
    private const int MostDecals = 60;

    private const int Shapes = 3;
    private const int Pixels = 256;

    /// <summary>How much darker a stain is where it is deep. Less than blood: bright slime would turn purple.</summary>
    private const double Core = 0.3;

    private const double GrowSeconds = 0.18;
    private const double FadeSeconds = 2.5;
    private const float HeightMetres = 1.6f;
    private const float SteepFade = 0.35f;

    private readonly Dictionary<BloodMasks, Task<Painting[]>> _painting = new();
    private readonly Dictionary<BloodMasks, Painted[]> _painted = new();
    private readonly List<Stain> _stains = new();

    private readonly record struct Painting(Image Colour, Image Surface);

    private readonly record struct Painted(Texture2D Colour, Texture2D Surface);

    private sealed class Stain
    {
      internal Decal Decal;
      internal Vector3 Size;
      internal float Opacity;
      internal double Age;
      internal double Seconds;
    }

    /// <summary>Paints the stains of <paramref name="masks"/> off the main thread, before a body needs them.</summary>
    public void Prepare(BloodMasks masks)
    {
      if (_painting.ContainsKey(masks) || _painted.ContainsKey(masks))
      {
        return;
      }

      var recipe = BloodLook.Load().ToRecipe() with { Fresh = Colors.White, Masks = masks, Core = Core };
      var atlas = BloodSplatTextures.LoadMasks();
      _painting[masks] = Task.Run(() => Paint(recipe, atlas));
    }

    /// <param name="width">In metres, of the pool in the middle. The spatter reaches further.</param>
    /// <param name="onGrass">Whether it colours the blades too, which costs a second decal.</param>
    public void Spill(BloodMasks masks, Vector3 at, float width, Color colour, double seconds, bool onGrass)
    {
      var painted = PaintedFor(masks);
      if (painted == null)
      {
        return;
      }

      var look = painted[GD.RandRange(0, Shapes - 1)];
      var across = width * (float)(BloodSplat.ExtentOf(Recipe) / Recipe.Size);
      var turn = GD.Randf() * 360.0f;

      var ground = Add(look.Colour, at, across, turn, RenderLayers.Terrain, colour, seconds);
      ground.TextureOrm = look.Surface;
      ground.NormalFade = SteepFade;
      if (onGrass)
      {
        // Without the shine, which on a blade mirrors the sky.
        Add(look.Colour, at, across, turn, RenderLayers.Grass, colour with { A = 0.6f }, seconds);
      }
    }

    public override void _Process(double delta)
    {
      for (var i = _stains.Count - 1; i >= 0; i--)
      {
        var stain = _stains[i];
        stain.Age += delta;
        if (stain.Age >= stain.Seconds + FadeSeconds)
        {
          RemoveAt(i);
          continue;
        }

        var grown = (float)Mathf.SmoothStep(0.0, 1.0, stain.Age / GrowSeconds);
        var left = (float)(1.0 - Mathf.SmoothStep(stain.Seconds, stain.Seconds + FadeSeconds, stain.Age));
        stain.Decal.Size = stain.Size * new Vector3(0.45f + 0.55f * grown, 1.0f, 0.45f + 0.55f * grown);
        stain.Decal.Modulate = stain.Decal.Modulate with { A = stain.Opacity * left };
      }
    }

    private static BloodRecipe Recipe => _recipe ??= BloodLook.Load().ToRecipe();

    private static BloodRecipe _recipe;

    private Decal Add(Texture2D texture, Vector3 at, float across, float turn, uint layer, Color colour, double seconds)
    {
      while (_stains.Count >= MostDecals)
      {
        RemoveAt(0);
      }

      var decal = new Decal
      {
        TextureAlbedo = texture,
        Size = new Vector3(across, HeightMetres, across),
        Position = at,
        RotationDegrees = new Vector3(0.0f, turn, 0.0f),
        CullMask = layer,
        Modulate = colour,
        UpperFade = 0.01f,
        LowerFade = 0.01f
      };
      AddChild(decal);
      _stains.Add(new Stain { Decal = decal, Size = decal.Size, Opacity = colour.A, Seconds = seconds });

      return decal;
    }

    private void RemoveAt(int index)
    {
      _stains[index].Decal.QueueFree();
      _stains.RemoveAt(index);
    }

    private Painted[] PaintedFor(BloodMasks masks)
    {
      if (_painted.TryGetValue(masks, out var painted))
      {
        return painted;
      }

      Prepare(masks);
      if (!_painting[masks].IsCompleted)
      {
        return null;
      }

      painted = Array.ConvertAll(
        _painting[masks].GetAwaiter().GetResult(),
        images => new Painted(ImageTexture.CreateFromImage(images.Colour), ImageTexture.CreateFromImage(images.Surface)));
      _painted[masks] = painted;
      _painting.Remove(masks);

      return painted;
    }

    private static Painting[] Paint(BloodRecipe recipe, byte[] atlas)
    {
      var paintings = new Painting[Shapes];
      for (var shape = 0; shape < Shapes; shape++)
      {
        var splat = new BloodSplat(recipe, atlas, seed: shape + 11, Pixels);
        var colour = Image.CreateFromData(Pixels, Pixels, false, Image.Format.Rgba8, splat.ColourAt(0.0));
        var surface = Image.CreateFromData(Pixels, Pixels, false, Image.Format.Rgb8, splat.SurfaceAt(0.0));
        colour.GenerateMipmaps();
        surface.GenerateMipmaps();
        paintings[shape] = new Painting(colour, surface);
      }

      return paintings;
    }
  }
}
