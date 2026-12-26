using System;
using System.Collections.Generic;
using Godot;

namespace BestiaBehemothClient.Game.World.Prefabs
{
  /// <summary>
  /// What a <see cref="PitchedRoof"/> is drawn as: courses of tiles that overlap down the slope, boards along the open
  /// edges, a row of tiles over every ridge, and timbered plaster under the gables.
  /// </summary>
  public static class RoofShell
  {
    /// <summary>The texture layers of <c>structure_piece.gdshader</c> a roof uses.</summary>
    public const int Plaster = 0;
    public const int Wood = 1;
    public const int Tiles = 3;

    public readonly record struct Corner(Vector3 At, Vector2 Uv);

    /// <summary>
    /// Four corners, clockwise seen from the side <paramref name="Normal"/> points to: Godot's front, which the
    /// two-sided shader lights by.
    /// </summary>
    public readonly record struct Face(Corner A, Corner B, Corner C, Corner D, Vector3 Normal, int Layer);

    /// <summary>Metres of roof the tile texture covers: six tiles across, four courses down.</summary>
    private const float TileTextureSpan = 2.4f;
    private const float TilesAcross = 6f;
    private const float CoursesDown = 4f;
    private const float Course = TileTextureSpan / CoursesDown;

    /// <summary>The v of a course's lower edge in the texture.</summary>
    private const float LipV = 0.135f;

    /// <summary>How far a course's lower edge stands over the one below it.</summary>
    private const float Lip = 0.06f;

    private const float BoardThickness = 0.1f;

    /// <summary>Wood and plaster textures repeat every two metres.</summary>
    private const float RepeatsPerMetre = 0.5f;

    /// <summary>The strips of v with the light and the dark wood, and how many metres one is wide.</summary>
    private static readonly (float Low, float High) LightWood = (0.02f, 0.29f);
    private static readonly (float Low, float High) DarkWood = (0.33f, 0.60f);
    private const float WoodStripWidth = 0.6f;

    private const float CapWidth = 0.24f;
    private const float CapRise = 0.16f;
    private const float CapEdge = 0.09f;

    /// <summary>Gable studs stand on the joints of the walls below them.</summary>
    private const float StudSpacing = 2f;
    private const float TimberWidth = 0.2f;
    private const float TimberDepth = 0.08f;

    public static List<Face> Of(PitchedRoof.Spec roof)
    {
      var faces = new List<Face>();
      foreach (var slope in PitchedRoof.Slopes(roof))
      {
        AddSlope(faces, slope);
      }

      foreach (var end in PitchedRoof.GableEnds(roof))
      {
        AddGableEnd(faces, end);
      }

      return faces;
    }

    /// <summary>A face's two triangles, or one where two of its corners are the same: the tip of a slope or gable.</summary>
    public static IEnumerable<Corner[]> TrianglesOf(Face face)
    {
      foreach (var triangle in new[] { new[] { face.A, face.B, face.C }, new[] { face.A, face.C, face.D } })
      {
        if (triangle[0].At != triangle[1].At && triangle[1].At != triangle[2].At && triangle[2].At != triangle[0].At)
        {
          yield return triangle;
        }
      }
    }

    private static void AddSlope(List<Face> faces, PitchedRoof.Slope slope)
    {
      var normal = slope.Normal;
      var along = (slope.EavesB - slope.EavesA).Normalized();
      var rise = slope.RidgeA - slope.EavesA;
      rise -= along * rise.Dot(along);
      var length = rise.Length();
      var up = rise / length;

      Vector3 SideA(float distance) => slope.EavesA.Lerp(slope.RidgeA, distance / length);
      Vector3 SideB(float distance) => slope.EavesB.Lerp(slope.RidgeB, distance / length);
      Vector2 TileUv(Vector3 at, float distance) =>
        new(at.Dot(along) / TileTextureSpan, LipV - distance / TileTextureSpan);

      for (var low = 0f; low < length - Lip; low += Course)
      {
        var high = Math.Min(low + Course, length);
        var (a, b, c, d) = (SideA(low), SideB(low), SideB(high), SideA(high));

        AddFace(faces, Tiles, normal,
          new Corner(a + normal * Lip, TileUv(a, low)), new Corner(b + normal * Lip, TileUv(b, low)),
          new Corner(c, TileUv(c, high)), new Corner(d, TileUv(d, high)));
        AddFace(faces, Tiles, -up,
          new Corner(a + normal * Lip, TileUv(a, low)), new Corner(b + normal * Lip, TileUv(b, low)),
          new Corner(b, TileUv(b, low - Lip)), new Corner(a, TileUv(a, low - Lip)));
        AddWood(faces, LightWood, -normal, along, up,
          a - normal * BoardThickness, b - normal * BoardThickness, c - normal * BoardThickness, d - normal * BoardThickness);
      }

      AddWood(faces, DarkWood, -up, along, normal,
        slope.EavesA, slope.EavesB, slope.EavesB - normal * BoardThickness, slope.EavesA - normal * BoardThickness);

      if (slope.HasVerges)
      {
        AddVerge(faces, slope.EavesA, slope.RidgeA, normal, -along);
        AddVerge(faces, slope.EavesB, slope.RidgeB, normal, along);
      }
      else
      {
        AddCap(faces, slope.EavesA, slope.RidgeA, normal, along);
        AddCap(faces, slope.EavesB, slope.RidgeB, normal, -along);
      }

      if (slope.RidgeA != slope.RidgeB)
      {
        AddCap(faces, slope.RidgeA, slope.RidgeB, normal, -up);
      }
    }

    /// <summary>The board that closes a slope's open side over a gable.</summary>
    private static void AddVerge(List<Face> faces, Vector3 eaves, Vector3 ridge, Vector3 normal, Vector3 outward)
    {
      var above = normal * (Lip + 0.04f);
      var below = -normal * (BoardThickness + 0.08f);
      var forward = outward * TimberDepth;
      var along = (ridge - eaves).Normalized();

      AddWood(faces, LightWood, outward, along, normal,
        eaves + forward + below, ridge + forward + below, ridge + forward + above, eaves + forward + above);
      AddWood(faces, LightWood, normal, along, outward,
        eaves + above, ridge + above, ridge + forward + above, eaves + forward + above);
      AddWood(faces, LightWood, -normal, along, outward,
        eaves + below, ridge + below, ridge + forward + below, eaves + forward + below);
      AddWood(faces, LightWood, -along, normal, outward,
        eaves + below, eaves + above, eaves + forward + above, eaves + forward + below);
    }

    /// <summary>One slope's half of the row of tiles over the edge where it meets the next slope.</summary>
    /// <param name="inward">Roughly from the edge into the slope.</param>
    private static void AddCap(List<Face> faces, Vector3 from, Vector3 to, Vector3 normal, Vector3 inward)
    {
      var along = (to - from).Normalized();
      inward = (inward - along * inward.Dot(along)).Normalized();
      var length = from.DistanceTo(to) / TileTextureSpan;

      var top = Vector3.Up * CapRise;
      var edge = inward * CapWidth + normal * CapEdge;
      AddFace(faces, Tiles, normal,
        new Corner(from + top, new Vector2(0.5f / TilesAcross, 0f)), new Corner(to + top, new Vector2(0.5f / TilesAcross, length)),
        new Corner(to + edge, new Vector2(0f, length)), new Corner(from + edge, Vector2.Zero));

      var foot = inward * CapWidth;
      AddFace(faces, Tiles, inward,
        new Corner(from + edge, Vector2.Zero), new Corner(to + edge, new Vector2(0f, length)),
        new Corner(to + foot, new Vector2(-CapEdge / TileTextureSpan, length)), new Corner(from + foot, new Vector2(-CapEdge / TileTextureSpan, 0f)));
    }

    private static void AddGableEnd(List<Face> faces, PitchedRoof.GableEnd end)
    {
      var across = (end.FootB - end.FootA).Normalized();
      var span = end.FootA.DistanceTo(end.FootB);
      var seat = Vector3.Up * PitchedRoof.Seat;

      Corner PlasterAt(Vector3 at) => new(at, new Vector2(at.Dot(across), -at.Y) * RepeatsPerMetre);

      AddFace(faces, Plaster, end.Outward,
        PlasterAt(end.FootA), PlasterAt(end.FootB), PlasterAt(end.FootB + seat), PlasterAt(end.FootA + seat));
      AddFace(faces, Plaster, end.Outward,
        PlasterAt(end.FootA + seat), PlasterAt(end.FootB + seat), PlasterAt(end.Apex), PlasterAt(end.Apex));

      for (var at = StudSpacing; at < span; at += StudSpacing)
      {
        var foot = end.FootA + across * at;
        AddTimber(faces, foot, foot + Vector3.Up * HeightAt(at, span), across, end.Outward);
      }

      var collar = HeightAt(StudSpacing, span) - TimberWidth;
      if (span > 3f * StudSpacing)
      {
        AddTimber(faces,
          end.FootA + across * StudSpacing + Vector3.Up * collar, end.FootB - across * StudSpacing + Vector3.Up * collar,
          Vector3.Up, end.Outward);
      }
    }

    /// <summary>How high a gable is over its foot, <paramref name="at"/> metres from one side.</summary>
    private static float HeightAt(float at, float span) => PitchedRoof.Seat + Math.Min(at, span - at) * PitchedRoof.Pitch;

    /// <summary>A beam on a wall's face: its front and its two long sides.</summary>
    private static void AddTimber(List<Face> faces, Vector3 from, Vector3 to, Vector3 across, Vector3 outward)
    {
      var along = (to - from).Normalized();
      var half = across * (TimberWidth / 2f);
      var front = outward * TimberDepth;

      AddWood(faces, LightWood, outward, along, across, from - half + front, to - half + front, to + half + front, from + half + front);
      foreach (var side in new[] { half, -half })
      {
        AddWood(faces, LightWood, side, along, outward, from + side, to + side, to + side + front, from + side + front);
      }
    }

    /// <summary>A wooden face with its grain <paramref name="along"/>, no wider <paramref name="across"/> than a strip.</summary>
    private static void AddWood(
      List<Face> faces, (float Low, float High) strip, Vector3 outward, Vector3 along, Vector3 across,
      Vector3 a, Vector3 b, Vector3 c, Vector3 d)
    {
      var start = Math.Min(Math.Min(a.Dot(across), b.Dot(across)), Math.Min(c.Dot(across), d.Dot(across)));

      Corner At(Vector3 at)
      {
        var width = Math.Min((at.Dot(across) - start) / WoodStripWidth, 1f);
        return new Corner(at, new Vector2(at.Dot(along) * RepeatsPerMetre, strip.High - width * (strip.High - strip.Low)));
      }

      AddFace(faces, Wood, outward, At(a), At(b), At(c), At(d));
    }

    /// <param name="outward">Which side of the face is its front; the normal is the face's own.</param>
    private static void AddFace(List<Face> faces, int layer, Vector3 outward, Corner a, Corner b, Corner c, Corner d)
    {
      var normal = (b.At - a.At).Cross(c.At - a.At).Normalized();
      faces.Add(normal.Dot(outward) < 0f
        ? new Face(a, b, c, d, -normal, layer)
        : new Face(a, d, c, b, normal, layer));
    }
  }
}
