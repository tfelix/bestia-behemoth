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

    /// <param name="IsRoofing">True for a slope, false for a gable end, which is wall.</param>
    public readonly record struct Triangle(Vector3 A, Vector3 B, Vector3 C, Vector3 Normal, bool IsRoofing);

    /// <summary>Rise per unit of run: about 35 degrees, a steep thatch and a moderate tile roof both.</summary>
    public const float Pitch = 0.7f;

    /// <summary>How far the roof reaches past the walls, in voxels, so the eaves throw the rain clear.</summary>
    public const float Overhang = 0.4f;

    /// <summary>Parses a prefab's <c>roof</c> field: <c>GABLE</c>, <c>HIP</c>, anything else is flat.</summary>
    public static Shape ShapeOf(string roof) => roof switch
    {
      "GABLE" => Shape.Gable,
      "HIP" => Shape.Hip,
      _ => Shape.Flat
    };

    /// <summary>The roof's triangles, each facing out of the building. None for a flat roof.</summary>
    public static List<Triangle> Triangles(Spec spec)
    {
      var triangles = new List<Triangle>();
      if (spec.Shape == Shape.Flat)
      {
        return triangles;
      }

      // Worked out with the ridge along x, then turned when the building is longer the other way.
      var alongX = spec.SizeX >= spec.SizeZ;
      var length = alongX ? spec.SizeX : spec.SizeZ;
      var span = alongX ? spec.SizeZ : spec.SizeX;
      var half = span / 2f;
      var ridge = spec.Eaves + half * Pitch;
      var eaves = spec.Eaves - Overhang * Pitch;
      var centre = new Vector3(length / 2f, spec.Eaves, half);

      // The ridge's two ends: at the gable walls (and past them with the overhang), or drawn in by half the span.
      var ridgeFrom = spec.Shape == Shape.Gable ? -Overhang : half;
      var ridgeTo = spec.Shape == Shape.Gable ? length + Overhang : length - half;
      var r0 = new Vector3(ridgeFrom, ridge, half);
      var r1 = new Vector3(ridgeTo, ridge, half);

      var near0 = new Vector3(-Overhang, eaves, -Overhang);
      var near1 = new Vector3(length + Overhang, eaves, -Overhang);
      var far0 = new Vector3(-Overhang, eaves, span + Overhang);
      var far1 = new Vector3(length + Overhang, eaves, span + Overhang);

      var local = new List<(Vector3 A, Vector3 B, Vector3 C, bool IsRoofing)>();
      if (spec.Shape == Shape.Gable)
      {
        // The ridge runs out over the gable ends as far as the eaves do, so each slope is one rectangle.
        local.Add((near0, near1, r1, true));
        local.Add((near0, r1, r0, true));
        local.Add((far0, r0, r1, true));
        local.Add((far0, r1, far1, true));
        // The gable ends are wall, standing on the wall line under the slopes.
        local.Add((new Vector3(0f, spec.Eaves, 0f), new Vector3(0f, spec.Eaves, span), new Vector3(0f, ridge, half), false));
        local.Add((new Vector3(length, spec.Eaves, 0f), new Vector3(length, spec.Eaves, span), new Vector3(length, ridge, half), false));
      }
      else
      {
        local.Add((near0, near1, r1, true));
        local.Add((near0, r1, r0, true));
        local.Add((far0, r0, r1, true));
        local.Add((far0, r1, far1, true));
        local.Add((near0, r0, far0, true));
        local.Add((near1, far1, r1, true));
      }

      foreach (var (a, b, c, isRoofing) in local)
      {
        triangles.Add(Outward(ToWorld(a, spec, alongX), ToWorld(b, spec, alongX), ToWorld(c, spec, alongX),
          ToWorld(centre, spec, alongX), isRoofing));
      }

      return triangles;
    }

    /// <summary>From the roof's own frame, ridge along x from the corner, into the world.</summary>
    private static Vector3 ToWorld(Vector3 local, Spec spec, bool alongX)
    {
      return alongX
        ? new Vector3(spec.MinX + local.X, local.Y, spec.MinZ + local.Z)
        : new Vector3(spec.MinX + local.Z, local.Y, spec.MinZ + local.X);
    }

    /// <summary>
    /// The triangle with its normal pointing away from the building's middle, wound clockwise seen from that side:
    /// Godot's front face. Wound the other way, the two-sided shader lights the outside as if it were the inside.
    /// </summary>
    private static Triangle Outward(Vector3 a, Vector3 b, Vector3 c, Vector3 middle, bool isRoofing)
    {
      // Counter-clockwise about this normal, by the right-hand rule.
      var normal = (b - a).Cross(c - a).Normalized();
      var centroid = (a + b + c) / 3f;
      if (normal.Dot(centroid - middle) < 0f)
      {
        return new Triangle(a, b, c, -normal, isRoofing);
      }

      return new Triangle(a, c, b, normal, isRoofing);
    }
  }
}
