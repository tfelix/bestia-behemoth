using System;
using System.Collections.Generic;
using Godot;

namespace BestiaBehemothClient.Game.Entity.Gore
{
  /// <summary>
  /// Cuts a body into pieces: every point of its skin goes to the nearest of a few seeds.
  /// </summary>
  /// <remarks>Uses only Godot's value types, so it runs on any thread and in the tests.</remarks>
  public sealed class BodyShatter
  {
    /// <summary>One bit each in <see cref="Corner.Cuts"/>.</summary>
    private const int MostSeeds = 32;

    private readonly Vector3[] _seeds;
    private readonly float _roughness;

    /// <param name="roughness">How far, in metres, the cuts stray from a straight one.</param>
    public BodyShatter(Vector3[] seeds, float roughness)
    {
      if (seeds.Length > MostSeeds)
      {
        throw new ArgumentException($"A body breaks into {MostSeeds} pieces at most, not {seeds.Length}.");
      }

      _seeds = seeds;
      _roughness = roughness;
    }

    /// <summary>
    /// Picks <paramref name="count"/> points of the skin that lie far from each other, so a limb or a head gets a
    /// piece of its own.
    /// </summary>
    /// <param name="skin">Triangles, three vertices each.</param>
    public static Vector3[] SeedsOn(IReadOnlyList<BodyVertex> skin, int count, Random random)
    {
      var triangles = skin.Count / 3;
      if (triangles == 0 || count <= 0)
      {
        return Array.Empty<Vector3>();
      }

      var seeds = new List<Vector3> { MiddleOf(skin, random.Next(triangles)) };
      var gaps = new float[triangles];
      Array.Fill(gaps, float.MaxValue);

      while (seeds.Count < count)
      {
        var farthest = 0;
        for (var i = 0; i < triangles; i++)
        {
          gaps[i] = Math.Min(gaps[i], MiddleOf(skin, i).DistanceSquaredTo(seeds[^1]));
          if (gaps[i] > gaps[farthest])
          {
            farthest = i;
          }
        }

        if (gaps[farthest] <= 0.0f)
        {
          break;
        }

        seeds.Add(MiddleOf(skin, farthest));
      }

      return seeds.ToArray();
    }

    /// <summary>What each seed gets of a body, in the order of the seeds.</summary>
    /// <param name="surfaces">Triangles, three vertices each, for each of the body's materials.</param>
    public BodyPiece[] Cut(IReadOnlyList<List<BodyVertex>> surfaces)
    {
      var pieces = Array.ConvertAll(_seeds, _ => new BodyPiece(surfaces.Count));
      for (var surface = 0; surface < surfaces.Count && pieces.Length > 0; surface++)
      {
        Cut(surfaces[surface], surface, pieces);
      }

      return pieces;
    }

    private void Cut(List<BodyVertex> skin, int surface, BodyPiece[] pieces)
    {
      var corners = new List<Corner>(8);
      var clipped = new List<Corner>(8);
      for (var i = 0; i + 2 < skin.Count; i += 3)
      {
        var a = At(skin[i]);
        var b = At(skin[i + 1]);
        var c = At(skin[i + 2]);
        var owner = NearestTo(a.Place);

        // The space around a seed is convex, so what holds all three corners holds the triangle.
        if (owner == NearestTo(b.Place) && owner == NearestTo(c.Place))
        {
          pieces[owner].Surfaces[surface].Add(a.Vertex);
          pieces[owner].Surfaces[surface].Add(b.Vertex);
          pieces[owner].Surfaces[surface].Add(c.Vertex);
          continue;
        }

        for (var seed = 0; seed < _seeds.Length; seed++)
        {
          corners.Clear();
          corners.Add(a);
          corners.Add(b);
          corners.Add(c);
          KeepAround(seed, ref corners, ref clipped);

          for (var corner = 1; corner + 1 < corners.Count; corner++)
          {
            pieces[seed].Surfaces[surface].Add(corners[0].Vertex);
            pieces[seed].Surfaces[surface].Add(corners[corner].Vertex);
            pieces[seed].Surfaces[surface].Add(corners[corner + 1].Vertex);
          }

          for (var corner = 0; corner < corners.Count; corner++)
          {
            var next = corners[(corner + 1) % corners.Count];
            if ((corners[corner].Cuts & next.Cuts) != 0)
            {
              pieces[seed].AddCutEdge(surface, corners[corner].Vertex, next.Vertex);
            }
          }
        }
      }
    }

    /// <param name="Place">Where the vertex is taken to be when the cuts are laid.</param>
    /// <param name="Cuts">The seeds whose cuts run through it, one bit each. An edge is cut where its ends share one.</param>
    private readonly record struct Corner(BodyVertex Vertex, Vector3 Place, uint Cuts);

    private Corner At(BodyVertex vertex) => new(vertex, vertex.Position + StrayAt(vertex.Position) * _roughness, 0);

    /// <summary>The same for the same place, or a seam between two triangles would tear open.</summary>
    private static Vector3 StrayAt(Vector3 place) => new(
      Mathf.Sin(place.Y * 23.0f + place.Z * 31.0f), Mathf.Sin(place.Z * 29.0f + place.X * 19.0f),
      Mathf.Sin(place.X * 27.0f + place.Y * 17.0f));

    /// <summary>Clips a polygon by the plane halfway to every other seed.</summary>
    private void KeepAround(int seed, ref List<Corner> corners, ref List<Corner> clipped)
    {
      for (var other = 0; other < _seeds.Length && corners.Count > 0; other++)
      {
        if (other == seed)
        {
          continue;
        }

        clipped.Clear();
        for (var i = 0; i < corners.Count; i++)
        {
          var from = corners[i];
          var to = corners[(i + 1) % corners.Count];
          var beyondFrom = Beyond(seed, other, from.Place);
          var beyondTo = Beyond(seed, other, to.Place);
          var keepsFrom = Keeps(seed, other, beyondFrom);

          if (keepsFrom)
          {
            clipped.Add(from);
          }

          if (keepsFrom != Keeps(seed, other, beyondTo))
          {
            clipped.Add(ComesFirst(from, to)
              ? CutBetween(from, to, beyondFrom / (beyondFrom - beyondTo), other)
              : CutBetween(to, from, beyondTo / (beyondTo - beyondFrom), other));
          }
        }

        (corners, clipped) = (clipped, corners);
      }
    }

    private static Corner CutBetween(Corner from, Corner to, float share, int other) => new(
      from.Vertex.Towards(to.Vertex, share), from.Place.Lerp(to.Place, share), from.Cuts & to.Cuts | 1u << other);

    /// <summary>
    /// The two triangles at an edge walk it in opposite directions. Cut in the same one, both get the very same corner.
    /// </summary>
    private static bool ComesFirst(Corner one, Corner other)
    {
      var (a, b) = (one.Vertex.Position, other.Vertex.Position);

      return (a.X, a.Y, a.Z).CompareTo((b.X, b.Y, b.Z)) < 0;
    }

    private int NearestTo(Vector3 place)
    {
      var nearest = 0;
      for (var i = 1; i < _seeds.Length; i++)
      {
        if (!Keeps(nearest, i, Beyond(nearest, i, place)))
        {
          nearest = i;
        }
      }

      return nearest;
    }

    /// <summary>How far past the plane halfway to <paramref name="other"/> a place is, not in metres.</summary>
    private float Beyond(int seed, int other, Vector3 place) =>
      (_seeds[other] - _seeds[seed]).Dot(place - (_seeds[other] + _seeds[seed]) * 0.5f);

    /// <summary>What lies on the plane itself goes to the first of the two, or a cut along an edge leaves a hole.</summary>
    private static bool Keeps(int seed, int other, float beyond) => beyond < 0.0f || (beyond == 0.0f && seed < other);

    private static Vector3 MiddleOf(IReadOnlyList<BodyVertex> skin, int triangle) =>
      (skin[triangle * 3].Position + skin[triangle * 3 + 1].Position + skin[triangle * 3 + 2].Position) / 3.0f;
  }
}
