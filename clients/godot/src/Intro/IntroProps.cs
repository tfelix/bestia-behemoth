using System;
using System.Collections.Generic;
using BestiaBehemothClient.Game.World;
using Protocol;
using Entry = Protocol.ChunkStaticEntitiesSMSG.Types.Entry;
using L = BestiaBehemothClient.Intro.IntroLayout;

namespace BestiaBehemothClient.Intro
{
  /// <summary>The trees and rocks of the intro map, as the static entities the zone streams per chunk column.</summary>
  public static class IntroProps
  {
    /// <summary>zone-server's <c>StaticEntityKind</c> ordinals.</summary>
    public const uint TreeKind = 0;
    public const uint BoulderKind = 33;

    private const uint TreeVariants = 10;
    private const uint BoulderVariants = 3;

    /// <summary>Clear of the ids the local zone gives to creatures and items.</summary>
    public const ulong FirstPropId = 2_000_000;

    /// <summary>Scattered, but the same on every run.</summary>
    private const int Seed = 7;

    private const int ForestTrees = 22;
    private const int TreesPerArenaCorner = 4;
    private const int ArenaCornerTiles = 24;

    /// <summary>The home's trees, placed by hand after the sketch.</summary>
    private static readonly (int X, int Y)[] HomeTrees =
    {
      (147, 195), (166, 195), (227, 195), (194, 233), (147, 238), (228, 238)
    };

    /// <summary>Across the canyon's mouth, as (tiles east of its middle, rows north of the arena).</summary>
    private static readonly (int Across, int North)[] CanyonBoulders =
    {
      (-3, 2), (0, 3), (3, 2), (-2, 4), (2, 5)
    };

    public static IEnumerable<(ChunkKey Column, Entry Prop)> All(int groundZ)
    {
      var random = new Random(Seed);
      var placed = new List<(int X, int Y)>();
      var nextId = FirstPropId;

      foreach (var tile in HomeTrees)
      {
        placed.Add(tile);
        yield return Tree(nextId++, tile, groundZ, random);
      }

      foreach (var tile in Scatter(random, L.Forest, ForestTrees, 5, placed))
      {
        yield return Tree(nextId++, tile, groundZ, random);
      }

      foreach (var corner in ArenaCorners())
      foreach (var tile in Scatter(random, corner, TreesPerArenaCorner, 6, placed))
      {
        yield return Tree(nextId++, tile, groundZ, random);
      }

      foreach (var entry in IntroHouse.Props(groundZ))
      {
        yield return (IntroHouse.Column, entry);
      }

      foreach (var (across, north) in CanyonBoulders)
      {
        var y = L.Arena.Top - north;
        var tile = ((int)Math.Floor(L.CanyonCentreX(y)) + across, y);
        yield return Prop(nextId++, BoulderKind, (uint)random.Next((int)BoulderVariants), tile, groundZ, 20, random);
      }
    }

    private static IEnumerable<TileRect> ArenaCorners()
    {
      var a = L.Arena;
      var span = ArenaCornerTiles - 1;
      yield return new TileRect(a.Left, a.Top, a.Left + span, a.Top + span);
      yield return new TileRect(a.Right - span, a.Top, a.Right, a.Top + span);
      yield return new TileRect(a.Left, a.Bottom - span, a.Left + span, a.Bottom);
      yield return new TileRect(a.Right - span, a.Bottom - span, a.Right, a.Bottom);
    }

    /// <summary>Up to <paramref name="count"/> tiles in <paramref name="area"/>, none closer than <paramref name="spacing"/>.</summary>
    private static IEnumerable<(int X, int Y)> Scatter(
      Random random, TileRect area, int count, int spacing, List<(int X, int Y)> placed)
    {
      // Kept off the area's rim, where a trunk would stand in the foot of the cliff.
      const int margin = 2;
      var found = 0;

      for (var attempt = 0; attempt < count * 40 && found < count; attempt++)
      {
        var tile = (X: random.Next(area.Left + margin, area.Right - margin + 1),
          Y: random.Next(area.Top + margin, area.Bottom - margin + 1));

        if (placed.Exists(p => Math.Abs(p.X - tile.X) < spacing && Math.Abs(p.Y - tile.Y) < spacing))
        {
          continue;
        }

        placed.Add(tile);
        found++;
        yield return tile;
      }
    }

    private static (ChunkKey, Entry) Tree(ulong id, (int X, int Y) tile, int groundZ, Random random) =>
      Prop(id, TreeKind, (uint)random.Next((int)TreeVariants), tile, groundZ, (uint)random.Next(45, 121), random);

    private static (ChunkKey, Entry) Prop(
      ulong id, uint kind, uint variant, (int X, int Y) tile, int groundZ, uint heightDm, Random random)
    {
      const int size = WorldLayout.ChunkSize;
      var column = new ChunkKey(tile.X / size, tile.Y / size, 0);

      return (column, new Entry
      {
        EntityId = id,
        Kind = kind,
        Variant = variant,
        LocalX = (uint)(tile.X % size),
        LocalY = (uint)(tile.Y % size),
        Z = groundZ,
        HeightDm = heightDm,
        YawCentiradians = (uint)random.Next(0, 628),
        Growth = GrowthStage.Grown
      });
    }
  }
}
