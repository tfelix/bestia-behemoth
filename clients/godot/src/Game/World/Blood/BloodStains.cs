using System;
using System.Collections.Generic;
using System.Linq;
using Godot;

namespace BestiaBehemothClient.Game.World.Blood
{
  /// <summary>
  /// Draws the blood near the camera: for each stain one decal on the ground and one on the grass.
  /// </summary>
  /// <remarks>
  /// Two, because blades take only part of the colour and none of the shine: a glossy blade mirrors the sky and
  /// turns the red pink.
  /// </remarks>
  public partial class BloodStains : Node3D
  {
    private const float ReachMetres = 70.0f;
    private const float FadeMetres = 15.0f;
    private const int MostDrawn = 40;
    private const double RefreshSeconds = 0.5;

    /// <summary>How far above and below its ground a decal reaches, for blood on a slope.</summary>
    private const float HeightMetres = 6.0f;

    /// <summary>How soon a slope is too steep to take blood, 0 to 1. Keeps a stain off the side of a cliff.</summary>
    private const float SteepFade = 0.35f;

    /// <summary>Takes the blue of the sky back out of the blades, which they show far more of than soil does.</summary>
    private static readonly Color OnBlades = new(1.0f, 0.75f, 0.7f);

    private readonly Dictionary<BloodStain, Drawn> _drawn = new();
    private readonly List<(BloodStain Stain, double Age, float Distance)> _near = new();
    private readonly HashSet<BloodStain> _wanted = new();

    private BloodLook _look;
    private BloodSplatTextures _textures;
    private IBloodStainSource _source;
    private Func<BloodStain, Vector3?> _groundOf;
    private double _refreshIn;

    private sealed class Drawn
    {
      internal Decal OnGround;
      internal Decal OnGrass;
      internal int Shape;

      /// <summary>Which age is shown, or -1 before any was painted.</summary>
      internal int Age = -1;
    }

    /// <param name="groundOf">Where a stain lies, or null while the ground there is not known.</param>
    public void Configure(Func<BloodStain, Vector3?> groundOf)
    {
      _look ??= BloodLook.Load();
      _textures ??= new BloodSplatTextures(_look);
      _groundOf = groundOf;
      Clear();
    }

    /// <summary>Where the stains come from. Setting it draws what is there already.</summary>
    public IBloodStainSource Source
    {
      get => _source;

      set
      {
        _source = value;
        Refresh();
      }
    }

    /// <summary>Has the stains read again on the next frame.</summary>
    public void Refresh() => _refreshIn = 0.0;

    public void Clear()
    {
      foreach (var drawn in _drawn.Values)
      {
        Free(drawn);
      }

      _drawn.Clear();
    }

    public override void _Process(double delta)
    {
      _refreshIn -= delta;
      if (_refreshIn > 0.0 || _source == null || _groundOf == null || GetViewport()?.GetCamera3D() is not { } camera)
      {
        return;
      }

      _refreshIn = RefreshSeconds;
      CollectNear(camera.GlobalPosition);
      RemoveUnwanted();

      foreach (var (stain, age, _) in _near)
      {
        Draw(stain, age);
      }

      _textures.KeepOnly(_drawn.Values.Select(drawn => (drawn.Shape, drawn.Age)));
    }

    private void CollectNear(Vector3 eye)
    {
      const float metres = (float)WorldLayout.VoxelSizeMetres;

      _near.Clear();
      _source.ForEachStain((stain, age) =>
      {
        var distance = new Vector2(stain.VoxelX * metres - eye.X, stain.VoxelY * metres - eye.Z).Length();
        if (distance < ReachMetres)
        {
          _near.Add((stain, age, distance));
        }
      });

      if (_near.Count > MostDrawn)
      {
        _near.Sort((a, b) => a.Distance.CompareTo(b.Distance));
        _near.RemoveRange(MostDrawn, _near.Count - MostDrawn);
      }
    }

    private void RemoveUnwanted()
    {
      _wanted.Clear();
      _wanted.UnionWith(_near.Select(near => near.Stain));

      foreach (var stain in _drawn.Keys.Where(stain => !_wanted.Contains(stain)).ToList())
      {
        Free(_drawn[stain]);
        _drawn.Remove(stain);
      }
    }

    private void Draw(BloodStain stain, double age)
    {
      if (!_drawn.TryGetValue(stain, out var drawn))
      {
        if (_groundOf(stain) is not { } ground)
        {
          return;
        }

        drawn = Place(stain, ground);
        _drawn[stain] = drawn;
      }

      var step = Math.Min((int)(age * BloodSplatTextures.Ages), BloodSplatTextures.Ages - 1);
      if (drawn.Age == step)
      {
        return;
      }

      var painted = _textures.Get(drawn.Shape, step);
      if (painted == null)
      {
        Refresh();
        return;
      }

      drawn.Age = step;
      drawn.OnGround.TextureAlbedo = painted.Colour;
      drawn.OnGround.TextureOrm = painted.Surface;
      drawn.OnGrass.TextureAlbedo = painted.Colour;
    }

    private Drawn Place(BloodStain stain, Vector3 ground)
    {
      var turn = (stain.Seed >> 4) % 360;
      var drawn = new Drawn
      {
        OnGround = NewDecal(ground, turn, RenderLayers.Terrain),
        OnGrass = NewDecal(ground, turn, RenderLayers.Grass),
        Shape = stain.Seed % BloodSplatTextures.Shapes
      };

      drawn.OnGround.NormalFade = SteepFade;
      drawn.OnGrass.AlbedoMix = _look.Blades;
      drawn.OnGrass.Modulate = OnBlades;

      return drawn;
    }

    private Decal NewDecal(Vector3 ground, float turnDegrees, uint layer)
    {
      var decal = new Decal
      {
        Size = new Vector3(_textures.ExtentMetres, HeightMetres, _textures.ExtentMetres),
        Position = ground,
        RotationDegrees = new Vector3(0.0f, turnDegrees, 0.0f),
        CullMask = layer,
        UpperFade = 0.01f,
        LowerFade = 0.01f,
        DistanceFadeEnabled = true,
        DistanceFadeBegin = ReachMetres - FadeMetres,
        DistanceFadeLength = FadeMetres
      };
      AddChild(decal);

      return decal;
    }

    private static void Free(Drawn drawn)
    {
      drawn.OnGround.QueueFree();
      drawn.OnGrass.QueueFree();
    }
  }
}
