using System.Collections.Generic;
using Godot;

namespace BestiaBehemothClient.Game.World
{
  /// <summary>The light a burning column throws on its surroundings: one lamp per patch of ground that is alight.</summary>
  internal sealed class GroundFireLights
  {
    private const int PatchMetres = 16;

    private const float MaxEnergy = 7f;
    private const float Range = 13f;
    private const float Attenuation = 1.1f;

    /// <summary>How high over the ground a lamp hangs, so the grass under it is lit from above and not blown out.</summary>
    private const float Height = 1.6f;

    /// <summary>How many flames at their peak bring a patch to about 63% of its brightness.</summary>
    private const float FlamesForBrightness = 14f;

    private static readonly Color Colour = new(1f, 0.5f, 0.18f);

    /// <summary>The seconds a flame stands, which the flame's shader reads as a global.</summary>
    private static readonly float BurnSeconds = (float)ProjectSettings
      .GetSetting("shader_globals/ground_fire_burn_seconds").AsGodotDictionary()["value"];

    private sealed class Patch
    {
      internal readonly List<(Vector3 Ground, FireCell Cell)> Cells = new();
      internal OmniLight3D Lamp;
      internal float Phase;
    }

    private readonly Node3D _parent;
    private readonly Dictionary<ChunkKey, Dictionary<Vector2I, Patch>> _columns = new();
    private readonly List<Vector2I> _dark = new();

    internal GroundFireLights(Node3D parent)
    {
      _parent = parent;
    }

    internal void Write(ChunkKey column, IReadOnlyList<(Vector3 Ground, FireCell Cell)> cells)
    {
      if (!_columns.TryGetValue(column, out var patches))
      {
        _columns[column] = patches = new Dictionary<Vector2I, Patch>();
      }

      foreach (var patch in patches.Values)
      {
        patch.Cells.Clear();
      }

      foreach (var (ground, cell) in cells)
      {
        var at = new Vector2I(Mathf.FloorToInt(ground.X / PatchMetres), Mathf.FloorToInt(ground.Z / PatchMetres));
        if (!patches.TryGetValue(at, out var patch))
        {
          patches[at] = patch = new Patch { Lamp = Lamp(), Phase = at.X * 2.4f + at.Y * 5.1f };
        }

        patch.Cells.Add((ground, cell));
      }

      _dark.Clear();
      foreach (var (at, patch) in patches)
      {
        if (patch.Cells.Count == 0)
        {
          patch.Lamp.QueueFree();
          _dark.Add(at);
        }
      }

      _dark.ForEach(at => patches.Remove(at));
    }

    /// <summary>Moves every lamp to where its patch burns highest now, and flickers it.</summary>
    /// <param name="darkness">
    /// 0 by day to 1 by night. The lamps are off by day: the sun outshines them, and lit grass costs the GPU a few milliseconds.
    /// </param>
    internal void Animate(float now, float darkness)
    {
      foreach (var patches in _columns.Values)
      {
        foreach (var patch in patches.Values)
        {
          var flames = 0f;
          var centre = Vector3.Zero;
          foreach (var (ground, cell) in patch.Cells)
          {
            var share = FlameShare(cell, now);
            flames += share;
            centre += ground * share;
          }

          patch.Lamp.Visible = flames * darkness > 0.01f;
          if (!patch.Lamp.Visible)
          {
            continue;
          }

          var flicker = 1f + 0.08f * Mathf.Sin(now * 11f + patch.Phase) + 0.06f * Mathf.Sin(now * 17.3f + patch.Phase * 2.7f);
          patch.Lamp.Position = centre / flames + Vector3.Up * Height;
          patch.Lamp.LightEnergy = MaxEnergy * darkness * (1f - Mathf.Exp(-flames / FlamesForBrightness)) * flicker;
        }
      }
    }

    internal void Remove(ChunkKey column)
    {
      if (_columns.Remove(column, out var patches))
      {
        Free(patches);
      }
    }

    internal void Clear()
    {
      foreach (var patches in _columns.Values)
      {
        Free(patches);
      }

      _columns.Clear();
    }

    private static void Free(Dictionary<Vector2I, Patch> patches)
    {
      foreach (var patch in patches.Values)
      {
        patch.Lamp.QueueFree();
      }
    }

    /// <summary>How much of a flame a cell still has, on the curve of <c>ground_flame.gdshader</c>.</summary>
    private static float FlameShare(FireCell cell, float now)
    {
      var age = now - cell.IgnitedAt;
      return Mathf.SmoothStep(0f, 0.6f, age) * (1f - Mathf.SmoothStep(0.2f, 0.8f, age / BurnSeconds));
    }

    private OmniLight3D Lamp()
    {
      var lamp = new OmniLight3D
      {
        LightColor = Colour,
        LightEnergy = 0f,
        OmniRange = Range,
        OmniAttenuation = Attenuation,
        LightSpecular = 0f,
        ShadowEnabled = false,
        DistanceFadeEnabled = true,
        DistanceFadeBegin = 60f,
        DistanceFadeLength = 20f,
        Visible = false
      };
      _parent.AddChild(lamp);

      return lamp;
    }
  }
}
