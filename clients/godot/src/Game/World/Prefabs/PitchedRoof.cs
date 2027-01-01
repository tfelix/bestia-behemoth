using System;
using System.Collections.Generic;
using Godot;

namespace BestiaBehemothClient.Game.World.Prefabs
{
  /// <summary>
  /// The pitched roof drawn over a prefab building in place of its flat roof pieces, which still decide walking,
  /// sight and shelter. Only what is drawn changes.
  /// </summary>
  /// <remarks>
  /// A gable rises across the building's short axis with its ridge along the long one, so a row of houses that stand
  /// gable to the street shows its gables to the street. A hip rises from all four walls to a shortened ridge. Both
  /// reach <see cref="Overhang"/> past the walls. Positions are in Godot's axes and voxels: x across, y up, z across.
  /// </remarks>
  public static class PitchedRoof
  {
    public enum Shape
    {
      Flat,
      Gable,
      Hip
    }

    /// <summary>One building's roof: the walls' outline, at the eaves.</summary>
    /// <param name="MinX">West wall, in voxels.</param>
    /// <param name="MinZ">North wall, in voxels: the server's y.</param>
    /// <param name="Eaves">Where the walls end and the roof begins, in voxels up.</param>
    public readonly record struct Spec(Shape Shape, float MinX, float MinZ, float SizeX, float SizeZ, float Eaves);

    /// <summary>One slope, its ridge no longer than its eaves. At a hip's narrow ends the ridge is a point.</summary>
    /// <param name="Normal">Out of the building.</param>
    /// <param name="HasVerges">Whether its sides end in the open over a gable, rather than meet the next slope.</param>
    public readonly record struct Slope(
      Vector3 EavesA, Vector3 EavesB, Vector3 RidgeB, Vector3 RidgeA, Vector3 Normal, bool HasVerges);

    /// <summary>The wall under a gable: a strip as high as <see cref="Seat"/> with the triangle on top.</summary>
    /// <param name="FootA">Where the wall below ends, at one side of the building.</param>
    /// <param name="Outward">Along the ridge, away from the building.</param>
    public readonly record struct GableEnd(Vector3 FootA, Vector3 FootB, Vector3 Apex, Vector3 Outward);

    /// <summary>Rise per unit of run: about 35 degrees, a steep thatch and a moderate tile roof both.</summary>
    public const float Pitch = 0.7f;

    /// <summary>How far the roof reaches past the walls, in voxels, so the eaves throw the rain clear.</summary>
    public const float Overhang = 0.4f;

    /// <summary>How far the slopes stand over the walls' top, in voxels: the beam along it stays under them.</summary>
    public const float Seat = 0.3f;

    /// <summary>Parses a prefab's <c>roof</c> field: <c>GABLE</c>, <c>HIP</c>, anything else is flat.</summary>
    public static Shape ShapeOf(string roof) => roof switch
    {
      "GABLE" => Shape.Gable,
      "HIP" => Shape.Hip,
      _ => Shape.Flat
    };

    /// <summary>The roof's slopes: two for a gable, four for a hip, none for a flat roof.</summary>
    public static List<Slope> Slopes(Spec spec)
    {
      var slopes = new List<Slope>();
      if (spec.Shape == Shape.Flat)
      {
        return slopes;
      }

      var (alongX, length, span) = Frame(spec);
      var half = span / 2f;
      var ridge = RidgeOf(spec);
      var eaves = spec.Eaves + Seat - Overhang * Pitch;
      var isGable = spec.Shape == Shape.Gable;

      // The ridge's two ends: out over the gable walls as far as the eaves reach, or drawn in by half the span.
      var ridge0 = ToWorld(new Vector3(isGable ? -Overhang : half, ridge, half), spec, alongX);
      var ridge1 = ToWorld(new Vector3(isGable ? length + Overhang : length - half, ridge, half), spec, alongX);
      var near0 = ToWorld(new Vector3(-Overhang, eaves, -Overhang), spec, alongX);
      var near1 = ToWorld(new Vector3(length + Overhang, eaves, -Overhang), spec, alongX);
      var far0 = ToWorld(new Vector3(-Overhang, eaves, span + Overhang), spec, alongX);
      var far1 = ToWorld(new Vector3(length + Overhang, eaves, span + Overhang), spec, alongX);

      slopes.Add(SlopeOf(near0, near1, ridge1, ridge0, isGable));
      slopes.Add(SlopeOf(far0, far1, ridge1, ridge0, isGable));
      if (!isGable)
      {
        slopes.Add(SlopeOf(near0, far0, ridge0, ridge0, false));
        slopes.Add(SlopeOf(near1, far1, ridge1, ridge1, false));
      }

      return slopes;
    }

    /// <summary>The walls under a gable roof's two open ends, or none.</summary>
    public static List<GableEnd> GableEnds(Spec spec)
    {
      var ends = new List<GableEnd>();
      if (spec.Shape != Shape.Gable)
      {
        return ends;
      }

      var (alongX, length, span) = Frame(spec);
      var outward = alongX ? Vector3.Right : Vector3.Back;
      foreach (var (at, away) in new[] { (0f, -outward), (length, outward) })
      {
        ends.Add(new GableEnd(
          ToWorld(new Vector3(at, spec.Eaves, 0f), spec, alongX),
          ToWorld(new Vector3(at, spec.Eaves, span), spec, alongX),
          ToWorld(new Vector3(at, RidgeOf(spec), span / 2f), spec, alongX),
          away));
      }

      return ends;
    }

    /// <summary>The ridge runs along the longer side, and is worked out along x.</summary>
    private static (bool AlongX, float Length, float Span) Frame(Spec spec)
    {
      var alongX = spec.SizeX >= spec.SizeZ;
      return alongX ? (true, spec.SizeX, spec.SizeZ) : (false, spec.SizeZ, spec.SizeX);
    }

    /// <summary>How high the ridge is.</summary>
    public static float RidgeOf(Spec spec) => spec.Eaves + Seat + Math.Min(spec.SizeX, spec.SizeZ) / 2f * Pitch;

    /// <summary>From the roof's own frame, ridge along x from the corner, into the world.</summary>
    private static Vector3 ToWorld(Vector3 local, Spec spec, bool alongX)
    {
      return alongX
        ? new Vector3(spec.MinX + local.X, local.Y, spec.MinZ + local.Z)
        : new Vector3(spec.MinX + local.Z, local.Y, spec.MinZ + local.X);
    }

    private static Slope SlopeOf(Vector3 eavesA, Vector3 eavesB, Vector3 ridgeB, Vector3 ridgeA, bool hasVerges)
    {
      var normal = (eavesB - eavesA).Cross(ridgeA - eavesA).Normalized();
      return new Slope(eavesA, eavesB, ridgeB, ridgeA, normal.Y < 0f ? -normal : normal, hasVerges);
    }
  }
}
