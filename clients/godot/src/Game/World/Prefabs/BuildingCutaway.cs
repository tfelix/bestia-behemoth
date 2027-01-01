using System;
using System.Collections.Generic;
using System.Linq;
using Godot;

namespace BestiaBehemothClient.Game.World.Prefabs
{
  /// <summary>
  /// Opens the building the player is in from above and closes it again behind them: what stands over their storey
  /// dissolves from the ridge down, and comes back from the walls up.
  /// </summary>
  public sealed class BuildingCutaway
  {
    /// <summary>One building that is open, opening or closing.</summary>
    public sealed class Opening
    {
      private const float SweepSeconds = 0.8f;
      private const float StoreySeconds = 0.45f;

      /// <summary>Less than half a storey, so that the lowest thing cut is gone when the sweep ends.</summary>
      private const float LongestFade = 1.3f;

      private float _from;
      private float _to;
      private float _elapsed;
      private float _seconds;

      /// <summary>Null while nothing is open here.</summary>
      public BuildingFootprint Building { get; private set; }

      /// <summary>What stands higher than this in the building is dissolving or gone.</summary>
      public float Height { get; private set; } = float.PositiveInfinity;

      /// <summary>Metres over <see cref="Height"/> it takes until nothing is left. None once the sweep has ended.</summary>
      public float Fade => Building == null ? 0f : Math.Min(LongestFade, Math.Abs(_to - Height));

      /// <summary>1 while the player's room is in full view, 0 once the roof is back.</summary>
      public float Openness { get; private set; }

      /// <summary>Where the walls of the player's storey end.</summary>
      public float WallTop { get; private set; }

      public bool IsEntered { get; private set; }

      public void Enter(BuildingFootprint building, float feet)
      {
        if (Building == null || !Building.SharesGroundWith(building))
        {
          Height = building.Ridge;
          Openness = 0f;
          IsEntered = false;
        }

        Building = building;
        var cut = building.CutHeightOver(feet);
        WallTop = BuildingFootprint.WallTopOf(cut);
        if (!IsEntered || cut != _to)
        {
          SweepTo(cut, IsEntered && Openness >= 1f ? StoreySeconds : SweepSeconds);
        }

        IsEntered = true;
      }

      public void Leave()
      {
        if (IsEntered)
        {
          IsEntered = false;
          SweepTo(Building.Ridge, SweepSeconds);
        }
      }

      public void Advance(float seconds)
      {
        if (Building == null)
        {
          return;
        }

        _elapsed = Math.Min(_elapsed + seconds, _seconds);
        Height = Mathf.Lerp(_from, _to, Mathf.SmoothStep(0f, 1f, _elapsed / _seconds));
        Openness = Mathf.MoveToward(Openness, IsEntered ? 1f : 0f, seconds / SweepSeconds);

        if (!IsEntered && _elapsed >= _seconds)
        {
          Building = null;
          Height = float.PositiveInfinity;
          Openness = 0f;
        }
      }

      private void SweepTo(float height, float seconds)
      {
        _from = Height;
        _to = height;
        _elapsed = 0f;
        _seconds = seconds;
      }
    }

    /// <summary>Two, so that one house can close while the next one opens.</summary>
    public IReadOnlyList<Opening> Openings { get; } = new[] { new Opening(), new Opening() };

    public BuildingFootprint Entered => Openings.FirstOrDefault(o => o.IsEntered)?.Building;

    public bool IsActive => Openings.Any(o => o.Building != null);

    /// <param name="entered">The building the player is in, or null outside.</param>
    /// <param name="feet">How high the player stands.</param>
    public void Follow(BuildingFootprint entered, float feet, float seconds)
    {
      var opening = entered == null
        ? null
        : Openings.FirstOrDefault(o => o.Building != null && o.Building.SharesGroundWith(entered))
          ?? Openings.MinBy(o => o.Building == null ? -1f : o.Openness);

      foreach (var other in Openings.Where(o => o != opening))
      {
        other.Leave();
      }

      opening?.Enter(entered, feet);
      foreach (var each in Openings)
      {
        each.Advance(seconds);
      }
    }

    /// <summary>Whether something at this place, in Godot's axes, is on a storey that is not drawn for now.</summary>
    public bool IsCut(Vector3 position)
    {
      var (x, y) = ((long)Math.Floor(position.X), (long)Math.Floor(position.Z));

      return Openings.Any(o => o.Building != null && position.Y > o.Height && o.Building.Contains(x, y));
    }
  }
}
