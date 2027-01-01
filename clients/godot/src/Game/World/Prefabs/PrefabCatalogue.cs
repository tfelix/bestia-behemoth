using System;
using System.Collections.Generic;
using System.Linq;
using System.Text.Json;
using BestiaBehemothClient.Bnet.Message.Map;
using BestiaBehemothClient.Game.World.Mesh;
using Godot;

namespace BestiaBehemothClient.Game.World.Prefabs
{
  /// <summary>
  /// The town buildings' prefabs, from <c>prefabs.json</c>: the client's copy of the server's prefab catalogue, so a
  /// building arrives as one line and is built here.
  /// </summary>
  /// <remarks>
  /// The server's <c>BuildingPrefabCatalogueTest</c> writes the file and fails when it goes stale. Coordinates are the
  /// server's: x and y across, z up.
  /// </remarks>
  public sealed class PrefabCatalogue
  {
    public const string ResourcePath = "res://Game/World/Prefabs/prefabs.json";

    /// <summary>The look of a wall with a window in it. Only the building's face changes: it blocks like any wall.</summary>
    public const int WindowVariant = 1;

    /// <summary>The look of a doorway with an unseen wall in it: its door is shut.</summary>
    public const int ShutVariant = 1;

    /// <param name="Kind">The piece's <c>StaticEntityKind</c> ordinal.</param>
    /// <param name="Variant">Which of its kind's looks it has, 0 for the plain one.</param>
    public readonly record struct Piece(int Kind, long X, long Y, long Z, int Turns, int Variant = 0);

    /// <summary>One rectangle of a prefab's footprint, in its own grid. A plain house is one, an L is two.</summary>
    public readonly record struct Wing(int X, int Y, int Width, int Depth);

    /// <summary>A wing's cells in the world: from MinX and MinY on, SizeX and SizeY of them.</summary>
    public readonly record struct PlacedWing(long MinX, long MinY, long SizeX, long SizeY);

    public sealed record Prefab(
      int Id, string Name, int Width, int Depth, int Storeys, string Roof, IReadOnlyList<Wing> Wings, IReadOnlyList<Piece> Pieces);

    private static PrefabCatalogue _shared;

    private readonly Dictionary<int, Prefab> _byId;

    private PrefabCatalogue(Dictionary<int, Prefab> byId)
    {
      _byId = byId;
    }

    /// <summary>The catalogue the game ships, read the first time anything asks.</summary>
    public static PrefabCatalogue Shared => _shared ??= Parse(FileAccess.GetFileAsString(ResourcePath));

    public static PrefabCatalogue Parse(string json)
    {
      var byId = new Dictionary<int, Prefab>();
      using var document = JsonDocument.Parse(json);

      foreach (var element in document.RootElement.EnumerateArray())
      {
        var pieces = new List<Piece>();
        foreach (var row in element.GetProperty("pieces").EnumerateArray())
        {
          pieces.Add(new Piece(row[0].GetInt32(), row[1].GetInt64(), row[2].GetInt64(), row[3].GetInt64(), row[4].GetInt32()));
        }

        var wings = new List<Wing>();
        foreach (var row in element.GetProperty("wings").EnumerateArray())
        {
          wings.Add(new Wing(row[0].GetInt32(), row[1].GetInt32(), row[2].GetInt32(), row[3].GetInt32()));
        }

        var prefab = new Prefab(
          element.GetProperty("id").GetInt32(),
          element.GetProperty("name").GetString(),
          element.GetProperty("width").GetInt32(),
          element.GetProperty("depth").GetInt32(),
          element.GetProperty("storeys").GetInt32(),
          element.GetProperty("roof").GetString(),
          wings,
          WithWindows(pieces));
        byId[prefab.Id] = prefab;
      }

      return new PrefabCatalogue(byId);
    }

    public bool TryGet(int id, out Prefab prefab) => _byId.TryGetValue(id, out prefab);

    /// <summary>
    /// A prefab's pieces set down in the world: turned <paramref name="turns"/> quarter turns about its cell (0, 0),
    /// which lands at the origin, standing at <paramref name="floorZ"/>. The server's <c>PrefabPlacement</c>.
    /// </summary>
    public static IEnumerable<Piece> Place(Prefab prefab, long originX, long originY, long floorZ, int turns)
    {
      foreach (var piece in prefab.Pieces)
      {
        var (dx, dy) = Turned(piece.X, piece.Y, turns);
        yield return piece with
        {
          X = originX + dx, Y = originY + dy, Z = floorZ + piece.Z, Turns = FloorMod(piece.Turns + turns, 4)
        };
      }
    }

    /// <summary>A placed prefab's pieces as static entries, which are drawn and walked like a player's.</summary>
    /// <remarks>
    /// Their ids are made up and negative, which no server id is, from the building's origin and the piece's place in
    /// the prefab: unique across the world, and nothing ever sends them back to the server.
    /// </remarks>
    public static IEnumerable<ChunkStaticEntitiesSMSG.Entry> EntriesOf(Prefab prefab, ChunkStructuresSMSG.PrefabPlacement placement)
    {
      var index = 0L;
      foreach (var piece in Place(prefab, placement.OriginX, placement.OriginY, placement.FloorZ, placement.Turns))
      {
        var id = -(((placement.OriginX & 0x1FFFFF) << 31) | ((placement.OriginY & 0x1FFFFF) << 10) | index++) - 1;
        yield return new ChunkStaticEntitiesSMSG.Entry
        {
          EntityId = id,
          Kind = piece.Kind,
          // Godot's axis order: its y is the server's z.
          Position = new Vector3I((int)piece.X, (int)piece.Z, (int)piece.Y),
          Yaw = (float)(piece.Turns * Math.PI / 2),
          Variant = piece.Variant,
          Growth = global::Protocol.GrowthStage.Grown
        };
      }
    }

    /// <summary>Whether an id is one that <see cref="EntriesOf"/> made up.</summary>
    public static bool IsPrefabPiece(long entityId) => entityId < 0;

    /// <summary>
    /// Puts a window in every second wall along a side, never next to a corner: the posts and the roof need the wall.
    /// </summary>
    private static List<Piece> WithWindows(List<Piece> pieces)
    {
      var walls = pieces.Where(p => p.Kind == StructurePieces.Wall || p.Kind == StructurePieces.Doorway).ToList();
      var starts = walls.Select(p => (SideOf(p), StartOf(p))).ToHashSet();

      return pieces.Select(piece =>
      {
        if (piece.Kind != StructurePieces.Wall)
        {
          return piece;
        }

        var side = SideOf(piece);
        var start = StartOf(piece);
        var first = start;
        while (starts.Contains((side, first - PieceLength)))
        {
          first -= PieceLength;
        }

        var isInside = first != start && starts.Contains((side, start + PieceLength));
        var isSecond = (start - first) / PieceLength % 2 == 1;
        return isInside && isSecond ? piece with { Variant = WindowVariant } : piece;
      }).ToList();
    }

    /// <summary>The line a wall stands on: its turn, how far out it is, and its storey.</summary>
    private static (int Turns, long Line, long Z) SideOf(Piece wall)
    {
      var (from, _) = WallPosts.EndsOf(wall);
      return (wall.Turns, wall.Turns % 2 == 0 ? from.X : from.Y, wall.Z);
    }

    private static long StartOf(Piece wall)
    {
      var (from, to) = WallPosts.EndsOf(wall);
      return wall.Turns % 2 == 0 ? Math.Min(from.Y, to.Y) : Math.Min(from.X, to.X);
    }

    /// <summary>
    /// The pitched roofs over a prefab set down this way, one for each wing, or none for a prefab with a flat one:
    /// each wing's walls' outline, at the height its roof pieces stand.
    /// </summary>
    public static List<PitchedRoof.Spec> RoofsOf(Prefab prefab, long originX, long originY, long floorZ, int turns)
    {
      var roofs = new List<PitchedRoof.Spec>();
      var shape = PitchedRoof.ShapeOf(prefab.Roof);
      if (shape == PitchedRoof.Shape.Flat)
      {
        return roofs;
      }

      var eaves = floorZ + prefab.Storeys * BuildingFootprint.StoreyHeight;
      foreach (var wing in WingsOf(prefab, originX, originY, turns))
      {
        roofs.Add(new PitchedRoof.Spec(shape, wing.MinX, wing.MinY, wing.SizeX, wing.SizeY, eaves));
      }

      return roofs;
    }

    /// <summary>A prefab's wings set down in the world, turned like its pieces.</summary>
    public static IEnumerable<PlacedWing> WingsOf(Prefab prefab, long originX, long originY, int turns)
    {
      foreach (var wing in prefab.Wings)
      {
        // The wing's first and last cell, turned; a cell spans one voxel past its index.
        var (ax, ay) = Turned(wing.X, wing.Y, turns);
        var (bx, by) = Turned(wing.X + wing.Width - 1, wing.Y + wing.Depth - 1, turns);

        yield return new PlacedWing(
          originX + Math.Min(ax, bx), originY + Math.Min(ay, by), Math.Abs(bx - ax) + 1, Math.Abs(by - ay) + 1);
      }
    }

    /// <summary>A wall or doorway is two cells long.</summary>
    private const int PieceLength = 2;

    /// <summary>The pieces' rotation: one turn takes x+ to y-.</summary>
    private static (long X, long Y) Turned(long x, long y, int turns) => FloorMod(turns, 4) switch
    {
      0 => (x, y),
      1 => (y, -x),
      2 => (-x, -y),
      _ => (-y, x)
    };

    private static int FloorMod(int value, int modulus) => ((value % modulus) + modulus) % modulus;
  }
}
