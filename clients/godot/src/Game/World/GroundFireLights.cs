using System.Collections.Generic;
using Godot;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>
  /// The light all burning ground throws on its surroundings after dark, bundled into a few lamps that follow the
  /// flames. Every lamp that reaches a pixel of dense grass costs, so there is one per stretch of fire, not per flame.
  /// </summary>
  internal sealed class GroundFireLights
  {
    /// <summary>Flames this close to a lamp are part of its light. Further off, a new lamp is lit for them.</summary>
    private const float SpacingMetres = 16f;

    /// <summary>With this many burning, the nearest lamp takes on flames however far off they are.</summary>
    private const int MaxLamps = 8;

    /// <summary>Flames are handed to lamps in patches of this size.</summary>
    private const int PatchMetres = 4;

    private const float GatherSeconds = 0.1f;

    /// <summary>Flames further from the camera than this get no lamp, so the few there are light what is seen.</summary>
    private const float MaxCameraDistance = 80f;

    private const float MaxEnergy = 9f;
    private const float Attenuation = 0.9f;

    /// <summary>How many flames at their peak bring a lamp to about 63% of its brightness.</summary>
    private const float FlamesForBrightness = 18f;

    /// <summary>How far a lamp shines past the flames it stands for, and how far at most.</summary>
    private const float RangePastFlames = 8f;
    private const float MaxRange = 24f;

    /// <summary>How high a lamp hangs. One for a long stretch of fire hangs higher, to light it evenly.</summary>
    private const float Height = 1.6f;
    private const float HeightPerMetre = 0.35f;

    /// <summary>How fast a lamp follows its flames, as the share of the way it covers in a second.</summary>
    private const float FollowPerSecond = 3f;

    /// <summary>A slow surge and quick licks on top of it, each as a share of the brightness and in changes a second.</summary>
    private const float SurgeDepth = 0.22f;
    private const float SurgeSpeed = 1.6f;
    private const float LickDepth = 0.13f;
    private const float LickSpeed = 3.5f;

    /// <summary>How far the light sways with the flames, in metres.</summary>
    private const float Sway = 0.35f;

    private static readonly Color LowColour = new(1f, 0.4f, 0.1f);
    private static readonly Color HighColour = new(1f, 0.58f, 0.24f);

    /// <summary>The seconds a flame stands, which the flame's shader reads as a global.</summary>
    private static readonly float BurnSeconds = (float)ProjectSettings
      .GetSetting("shader_globals/ground_fire_burn_seconds").AsGodotDictionary()["value"];

    /// <summary>Flames weighted by how high they burn: <see cref="Sum"/> over <see cref="Flames"/> is their centre.</summary>
    private struct Glow
    {
      internal Vector3 Sum;
      internal float Flames;

      internal readonly Vector3 Centre => Sum / Flames;

      internal void Add(Vector3 at, float flames)
      {
        Sum += at * flames;
        Flames += flames;
      }
    }

    private sealed class Lamp
    {
      internal OmniLight3D Light;
      internal float Phase;

      internal Glow Glow;
      internal Vector3 Centre;
      internal float Spread;

      /// <summary>What is drawn, easing towards the three above.</summary>
      internal Vector3 At;
      internal float Flames;
      internal float Reach;
    }

    private readonly Node3D _parent;
    private readonly Dictionary<ChunkKey, List<(Vector3 Ground, FireCell Cell)>> _columns = new();
    private readonly Dictionary<Vector2I, Glow> _patches = new();
    private readonly List<Lamp> _lamps = new();
    private readonly FastNoiseLite _noise = new()
    {
      NoiseType = FastNoiseLite.NoiseTypeEnum.Simplex, FractalType = FastNoiseLite.FractalTypeEnum.None, Frequency = 1f
    };

    private float _gatherAt;
    private int _lampsLit;

    internal GroundFireLights(Node3D parent)
    {
      _parent = parent;
    }

    internal void Write(ChunkKey column, IReadOnlyList<(Vector3 Ground, FireCell Cell)> cells)
    {
      if (!_columns.TryGetValue(column, out var kept))
      {
        _columns[column] = kept = new List<(Vector3, FireCell)>();
      }

      kept.Clear();
      kept.AddRange(cells);
    }

    internal void Remove(ChunkKey column) => _columns.Remove(column);

    internal void Clear()
    {
      _columns.Clear();
      _lamps.ForEach(lamp => lamp.Light.QueueFree());
      _lamps.Clear();
    }

    /// <summary>Moves the lamps after their flames and flickers them.</summary>
    /// <param name="darkness">0 by day to 1 by night. By day the sun outshines the lamps, so none burn.</param>
    internal void Animate(float now, float delta, float darkness)
    {
      if (now >= _gatherAt)
      {
        _gatherAt = now + GatherSeconds;
        Gather(now, darkness);
        HandOut();
      }

      var follow = 1f - Mathf.Exp(-FollowPerSecond * delta);
      for (var i = _lamps.Count - 1; i >= 0; i--)
      {
        var lamp = _lamps[i];
        lamp.At = lamp.At.Lerp(lamp.Centre, follow);
        lamp.Flames = Mathf.Lerp(lamp.Flames, lamp.Glow.Flames, follow);
        lamp.Reach = Mathf.Lerp(lamp.Reach, lamp.Spread, follow);

        if (lamp.Glow.Flames <= 0f && lamp.Flames < 0.05f)
        {
          lamp.Light.QueueFree();
          _lamps.RemoveAt(i);
          continue;
        }

        Flicker(lamp, now, darkness);
      }
    }

    private void Gather(float now, float darkness)
    {
      _patches.Clear();
      if (darkness <= 0f || _parent.GetViewport().GetCamera3D() is not { } camera)
      {
        return;
      }

      var eye = _parent.ToLocal(camera.GlobalPosition);

      foreach (var cells in _columns.Values)
      {
        foreach (var (ground, cell) in cells)
        {
          var flames = FlameShare(cell, now);
          if (flames <= 0f || ground.DistanceSquaredTo(eye) > MaxCameraDistance * MaxCameraDistance)
          {
            continue;
          }

          var patch = new Vector2I(Mathf.FloorToInt(ground.X / PatchMetres), Mathf.FloorToInt(ground.Z / PatchMetres));
          _patches.TryGetValue(patch, out var glow);
          glow.Add(ground, flames);
          _patches[patch] = glow;
        }
      }
    }

    /// <summary>Gives every patch to the nearest lamp and moves each lamp to the middle of what it was given.</summary>
    private void HandOut()
    {
      foreach (var lamp in _lamps)
      {
        lamp.Glow = default;
        lamp.Spread = 0f;
      }

      foreach (var patch in _patches.Values)
      {
        var at = patch.Centre;
        var lamp = NearestTo(at, out var distance);
        if (lamp == null || (distance > SpacingMetres && _lamps.Count < MaxLamps))
        {
          lamp = Light(at);
          distance = 0f;
        }

        lamp.Glow.Add(at, patch.Flames);
        lamp.Spread = Mathf.Max(lamp.Spread, distance);
      }

      foreach (var lamp in _lamps)
      {
        if (lamp.Glow.Flames > 0f)
        {
          lamp.Centre = lamp.Glow.Centre;
        }
      }
    }

    private Lamp NearestTo(Vector3 at, out float distance)
    {
      Lamp nearest = null;
      distance = float.PositiveInfinity;
      foreach (var lamp in _lamps)
      {
        var away = new Vector2(at.X - lamp.Centre.X, at.Z - lamp.Centre.Z).Length();
        if (away < distance)
        {
          nearest = lamp;
          distance = away;
        }
      }

      return nearest;
    }

    private Lamp Light(Vector3 at)
    {
      var light = new OmniLight3D
      {
        LightEnergy = 0f,
        OmniAttenuation = Attenuation,
        LightSpecular = 0f,
        ShadowEnabled = false,
        DistanceFadeEnabled = true,
        DistanceFadeBegin = MaxCameraDistance - 20f,
        DistanceFadeLength = 20f
      };
      _parent.AddChild(light);

      var lamp = new Lamp { Light = light, Phase = _lampsLit++ * 17.3f, Centre = at, At = at };
      _lamps.Add(lamp);

      return lamp;
    }

    private void Flicker(Lamp lamp, float now, float darkness)
    {
      var surge = _noise.GetNoise2D(now * SurgeSpeed, lamp.Phase);
      var lick = _noise.GetNoise2D(now * LickSpeed, lamp.Phase + 5f);
      var sway = new Vector3(
        _noise.GetNoise2D(now * SurgeSpeed * 2f, lamp.Phase + 9f), 0.5f * lick,
        _noise.GetNoise2D(now * SurgeSpeed * 2f, lamp.Phase + 13f));

      var brightness = 1f - Mathf.Exp(-lamp.Flames / FlamesForBrightness);
      lamp.Light.LightEnergy = MaxEnergy * darkness * brightness * (1f + SurgeDepth * surge + LickDepth * lick);
      lamp.Light.LightColor = LowColour.Lerp(HighColour, Mathf.Clamp(0.5f + 0.5f * (surge + lick), 0f, 1f));
      lamp.Light.OmniRange = Mathf.Min(RangePastFlames + lamp.Reach, MaxRange);
      lamp.Light.Position = lamp.At + Vector3.Up * (Height + HeightPerMetre * lamp.Reach) + sway * Sway;
    }

    /// <summary>How much of a flame a cell still has, on the curve of <c>ground_flame.gdshader</c>.</summary>
    private static float FlameShare(FireCell cell, float now)
    {
      var age = now - cell.IgnitedAt;
      return Mathf.SmoothStep(0f, 0.6f, age) * (1f - Mathf.SmoothStep(0.2f, 0.8f, age / BurnSeconds));
    }
  }
}
