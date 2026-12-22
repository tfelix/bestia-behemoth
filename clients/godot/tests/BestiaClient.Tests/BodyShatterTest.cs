using System;
using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Game.Entity.Gore;
using Godot;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  /// <summary>That a body cut into pieces is still the same body, only in pieces.</summary>
  public class BodyShatterTest
  {
    private const float Exact = 0.001f;

    [Theory]
    [InlineData(2, 0.0f)]
    [InlineData(9, 0.0f)]
    [InlineData(9, 0.05f)]
    [InlineData(24, 0.05f)]
    public void The_pieces_cover_the_whole_skin_once(int count, float roughness)
    {
      var skin = Box();

      var pieces = new BodyShatter(BodyShatter.SeedsOn(skin, count, new Random(7)), roughness).Cut(new[] { skin });

      Assert.Equal(count, pieces.Length);
      Assert.InRange(pieces.Sum(piece => AreaOf(piece.Surfaces[0])), AreaOf(skin) * (1.0f - Exact), AreaOf(skin) * (1.0f + Exact));
    }

    [Fact]
    public void Every_seed_gets_a_piece()
    {
      var skin = Box();

      var pieces = new BodyShatter(BodyShatter.SeedsOn(skin, 12, new Random(3)), 0.0f).Cut(new[] { skin });

      Assert.All(pieces, piece => Assert.True(AreaOf(piece.Surfaces[0]) > 0.0f));
    }

    [Theory]
    [InlineData(2, 0.0f)]
    [InlineData(9, 0.05f)]
    [InlineData(24, 0.0f)]
    public void A_closed_piece_has_no_hole_left(int count, float roughness)
    {
      var skin = Box();

      for (var seed = 0; seed < 40; seed++)
      {
        var pieces = new BodyShatter(BodyShatter.SeedsOn(skin, count, new Random(seed)), roughness).Cut(new[] { skin });
        foreach (var piece in pieces)
        {
          piece.Close();
        }

        // Only an edge at a hole has a triangle on one side alone.
        Assert.All(pieces, piece => Assert.All(EdgesOf(piece.Surfaces[0]), uses => Assert.Equal(0, uses % 2)));
      }
    }

    [Fact]
    public void A_cut_strand_stays_open()
    {
      var strand = Box().Take(6).ToList();
      var piece = new BodyShatter(BodyShatter.SeedsOn(strand, 2, new Random(1)), 0.0f).Cut(new[] { strand })[0];
      var before = piece.Surfaces[0].Count;

      piece.Close();

      Assert.Equal(before, piece.Surfaces[0].Count);
    }

    [Fact]
    public void A_piece_keeps_its_materials_apart()
    {
      var skin = Box();
      var half = skin.Count / 2;
      var surfaces = new[] { skin.Take(half).ToList(), skin.Skip(half).ToList() };

      var pieces = new BodyShatter(BodyShatter.SeedsOn(skin, 5, new Random(2)), 0.0f).Cut(surfaces);

      for (var i = 0; i < surfaces.Length; i++)
      {
        Assert.InRange(pieces.Sum(piece => AreaOf(piece.Surfaces[i])), AreaOf(surfaces[i]) - Exact, AreaOf(surfaces[i]) + Exact);
      }
    }

    [Fact]
    public void A_straight_cut_leaves_each_point_with_its_nearest_seed()
    {
      var skin = Box();
      var seeds = BodyShatter.SeedsOn(skin, 6, new Random(5));

      var pieces = new BodyShatter(seeds, 0.0f).Cut(new[] { skin });

      for (var i = 0; i < seeds.Length; i++)
      {
        Assert.All(pieces[i].Surfaces[0], vertex =>
          Assert.True(vertex.Position.DistanceTo(seeds[i]) <= seeds.Min(seed => vertex.Position.DistanceTo(seed)) + Exact));
      }
    }

    [Fact]
    public void What_the_material_reads_runs_on_across_a_cut()
    {
      var skin = Box();

      var pieces = new BodyShatter(BodyShatter.SeedsOn(skin, 9, new Random(1)), 0.05f).Cut(new[] { skin });

      // The test body carries its own place in every channel, so a cut that mixed one wrong shows at once.
      Assert.All(pieces.SelectMany(piece => piece.Surfaces[0]), vertex =>
      {
        Assert.InRange(vertex.Uv.DistanceTo(new Vector2(vertex.Position.X, vertex.Position.Y)), 0.0f, Exact);
        Assert.InRange(vertex.Uv2.DistanceTo(new Vector2(vertex.Position.Z, vertex.Position.X)), 0.0f, Exact);
        Assert.InRange(Math.Abs(vertex.Colour.R - vertex.Position.Y), 0.0f, Exact);
      });
    }

    [Fact]
    public void A_skin_too_small_for_all_pieces_gives_as_many_as_it_can()
    {
      var triangle = Box().Take(3).ToList();

      var seeds = BodyShatter.SeedsOn(triangle, 9, new Random(1));

      Assert.Single(seeds);
      Assert.Equal(3, new BodyShatter(seeds, 0.0f).Cut(new[] { triangle }).Single().Surfaces[0].Count);
    }

    [Fact]
    public void Nothing_cannot_be_cut()
    {
      var nothing = new List<BodyVertex>();

      Assert.Empty(new BodyShatter(BodyShatter.SeedsOn(nothing, 9, new Random(1)), 0.0f).Cut(new[] { nothing }));
    }

    /// <summary>A box of 1 by 2 by 0.5 metres, each side cut into a few triangles.</summary>
    private static List<BodyVertex> Box()
    {
      const int Steps = 4;
      var size = new Vector3(1.0f, 2.0f, 0.5f);
      var skin = new List<BodyVertex>();

      foreach (var normal in new[] { Vector3.Right, Vector3.Left, Vector3.Up, Vector3.Down, Vector3.Back, Vector3.Forward })
      {
        var across = new Vector3(normal.Y, normal.Z, normal.X);
        var along = normal.Cross(across);

        BodyVertex At(int x, int y)
        {
          var place = (normal + across * (2.0f * x / Steps - 1.0f) + along * (2.0f * y / Steps - 1.0f)) * 0.5f * size;

          return new BodyVertex(
            place, normal, new Vector4(across.X, across.Y, across.Z, 1.0f), new Color(place.Y, 0.0f, 0.0f),
            new Vector2(place.X, place.Y), new Vector2(place.Z, place.X));
        }

        for (var x = 0; x < Steps; x++)
        {
          for (var y = 0; y < Steps; y++)
          {
            skin.AddRange(new[] { At(x, y), At(x + 1, y), At(x + 1, y + 1), At(x, y), At(x + 1, y + 1), At(x, y + 1) });
          }
        }
      }

      return skin;
    }

    /// <summary>How many triangles use each edge.</summary>
    private static IEnumerable<int> EdgesOf(IReadOnlyList<BodyVertex> skin)
    {
      var uses = new Dictionary<(Vector3I, Vector3I), int>();
      for (var i = 0; i < skin.Count; i++)
      {
        var from = (Vector3I)(skin[i].Position / 0.000217f).Round();
        var to = (Vector3I)(skin[i % 3 == 2 ? i - 2 : i + 1].Position / 0.000217f).Round();
        if (from != to)
        {
          var edge = from < to ? (from, to) : (to, from);
          uses[edge] = uses.GetValueOrDefault(edge) + 1;
        }
      }

      return uses.Values;
    }

    private static float AreaOf(IReadOnlyList<BodyVertex> skin)
    {
      var area = 0.0f;
      for (var i = 0; i < skin.Count; i += 3)
      {
        area += (skin[i + 1].Position - skin[i].Position).Cross(skin[i + 2].Position - skin[i].Position).Length() * 0.5f;
      }

      return area;
    }
  }
}
