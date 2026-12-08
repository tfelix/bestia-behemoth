using System;
using System.Collections.Generic;
using System.Text.Json;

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

    /// <param name="Kind">The piece's <c>StaticEntityKind</c> ordinal.</param>
    public readonly record struct Piece(int Kind, long X, long Y, long Z, int Turns);

    public sealed record Prefab(int Id, string Name, int Width, int Depth, int Storeys, string Roof, IReadOnlyList<Piece> Pieces);

    private static PrefabCatalogue _shared;

    private readonly Dictionary<int, Prefab> _byId;

    private PrefabCatalogue(Dictionary<int, Prefab> byId)
    {
      _byId = byId;
    }

    /// <summary>The catalogue the game ships, read the first time anything asks.</summary>
    public static PrefabCatalogue Shared => _shared ??= Parse(Godot.FileAccess.GetFileAsString(ResourcePath));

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

        var prefab = new Prefab(
          element.GetProperty("id").GetInt32(),
          element.GetProperty("name").GetString(),
          element.GetProperty("width").GetInt32(),
          element.GetProperty("depth").GetInt32(),
          element.GetProperty("storeys").GetInt32(),
          element.GetProperty("roof").GetString(),
          pieces);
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
        yield return new Piece(piece.Kind, originX + dx, originY + dy, floorZ + piece.Z, FloorMod(piece.Turns + turns, 4));
      }
    }

    /// <summary>
    /// The pitched roof over a prefab set down this way, or null for a prefab with a flat one: its walls' outline, at
    /// the height its roof pieces stand.
    /// </summary>
    public static PitchedRoof.Spec? RoofOf(Prefab prefab, long originX, long originY, long floorZ, int turns)
    {
      var shape = PitchedRoof.ShapeOf(prefab.Roof);
      if (shape == PitchedRoof.Shape.Flat)
      {
        return null;
      }

      // The footprint's first and last cell, turned; a cell spans one voxel past its index.
      var (ax, ay) = Turned(0, 0, turns);
      var (bx, by) = Turned(prefab.Width - 1, prefab.Depth - 1, turns);
      var minX = originX + Math.Min(ax, bx);
      var minY = originY + Math.Min(ay, by);
      var sizeX = Math.Abs(bx - ax) + 1;
      var sizeY = Math.Abs(by - ay) + 1;

      return new PitchedRoof.Spec(shape, minX, minY, sizeX, sizeY, floorZ + prefab.Storeys * StoreyHeight);
    }

    /// <summary>A storey is three voxels: three metres of wall, and the roof stands on the last.</summary>
    private const int StoreyHeight = 3;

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
