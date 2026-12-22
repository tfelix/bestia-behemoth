using System;
using System.Collections.Generic;
using System.Linq;
using Godot;

namespace BestiaBehemothClient.Game.Entity.Gore
{
  /// <summary>What one seed got of a body: its share of the skin, and the edges along which it was cut off.</summary>
  public sealed class BodyPiece
  {
    /// <summary>How far a cut face reaches into the body, as a share of the piece's width.</summary>
    private const float Depth = 0.4f;

    /// <summary>How much a cut face is shaded as one, 0 to show each of its folds.</summary>
    private const float Smoothness = 0.55f;

    /// <summary>
    /// Corners in the same cell of a grid this fine are the same one. An odd number, because models have their corners
    /// at round ones, and on a cell's border two of the same would part.
    /// </summary>
    private const float SamePlace = 0.000217f;

    private readonly List<CutEdge> _cutEdges = new();

    private readonly record struct CutEdge(int Surface, BodyVertex Start, BodyVertex End);

    public BodyPiece(int surfaces)
    {
      Surfaces = Enumerable.Range(0, surfaces).Select(_ => new List<BodyVertex>()).ToArray();
    }

    /// <summary>Triangles for each surface of the body, three vertices each.</summary>
    public List<BodyVertex>[] Surfaces { get; }

    public bool IsEmpty => Surfaces.All(skin => skin.Count == 0);

    internal void AddCutEdge(int surface, BodyVertex start, BodyVertex end) => _cutEdges.Add(new CutEdge(surface, start, end));

    /// <summary>
    /// Closes every ring of cut edges with a face that reaches into the body, so the piece is a chunk and not a shell.
    /// An open edge, as a cut through a strand of hair leaves it, stays open.
    /// </summary>
    /// <remarks>The faces show the world their back, which is what the uber shader's <c>fx_inside</c> paints.</remarks>
    public void Close()
    {
      var inwards = InwardReach();
      foreach (var ring in RingsOf(_cutEdges))
      {
        var middle = Vector3.Zero;
        var length = 0.0f;
        foreach (var edge in ring)
        {
          var part = edge.Start.Position.DistanceTo(edge.End.Position);
          middle += (edge.Start.Position + edge.End.Position) * 0.5f * part;
          length += part;
        }

        var tip = middle / length + inwards;
        var facing = Vector3.Zero;
        foreach (var edge in ring)
        {
          facing += (tip - edge.Start.Position).Cross(edge.End.Position - edge.Start.Position);
        }

        facing = facing.Normalized();
        foreach (var (surface, start, end) in ring)
        {
          var normal = (tip - start.Position).Cross(end.Position - start.Position).Normalized();
          if (normal != Vector3.Zero)
          {
            normal = normal.Lerp(facing, Smoothness).Normalized();
            Surfaces[surface].Add(start with { Normal = normal });
            Surfaces[surface].Add(end with { Normal = normal });
            Surfaces[surface].Add(start with { Position = tip, Normal = normal });
          }
        }
      }
    }

    /// <summary>
    /// From a cut towards the inside of the body. Long for a patch of skin, short for a limb, whose skin faces all ways.
    /// </summary>
    private Vector3 InwardReach()
    {
      var facing = Vector3.Zero;
      var area = 0.0f;
      foreach (var skin in Surfaces)
      {
        for (var i = 0; i + 2 < skin.Count; i += 3)
        {
          var triangle = (skin[i + 2].Position - skin[i].Position).Cross(skin[i + 1].Position - skin[i].Position) * 0.5f;
          facing += triangle;
          area += triangle.Length();
        }
      }

      return area > 0.0f ? -facing / area * Mathf.Sqrt(area) * Depth : Vector3.Zero;
    }

    private static IEnumerable<List<CutEdge>> RingsOf(List<CutEdge> edges)
    {
      var corners = new Dictionary<Vector3I, int>();
      var joined = new List<int>();
      var ends = new List<int>();

      int CornerAt(Vector3 position)
      {
        var place = (Vector3I)(position / SamePlace).Round();
        if (!corners.TryGetValue(place, out var corner))
        {
          corner = joined.Count;
          corners[place] = corner;
          joined.Add(corner);
          ends.Add(0);
        }

        return corner;
      }

      int RingOf(int corner)
      {
        while (joined[corner] != corner)
        {
          joined[corner] = joined[joined[corner]];
          corner = joined[corner];
        }

        return corner;
      }

      var real = new List<(CutEdge Edge, int Corner)>(edges.Count);
      foreach (var edge in edges)
      {
        var start = CornerAt(edge.Start.Position);
        var end = CornerAt(edge.End.Position);
        if (start == end)
        {
          continue;
        }

        ends[start]++;
        ends[end]++;
        joined[RingOf(start)] = RingOf(end);
        real.Add((edge, start));
      }

      // In a closed ring every edge that arrives at a corner also leaves it.
      var open = Enumerable.Range(0, ends.Count).Where(corner => ends[corner] % 2 != 0).Select(RingOf).ToHashSet();

      return real.GroupBy(edge => RingOf(edge.Corner))
        .Where(ring => !open.Contains(ring.Key))
        .Select(ring => ring.Select(edge => edge.Edge).ToList());
    }
  }
}
