using System.Collections.Generic;
using BestiaBehemothClient.Game.World.Mesh;

namespace BestiaBehemothClient.Game.World.Prefabs
{
  /// <summary>
  /// Where a timber post covers the joint between wall pieces: at every corner, junction and free end, but not where two
  /// walls run on in a line.
  /// </summary>
  public static class WallPosts
  {
    /// <summary>A corner between four cells, by the cell to its x+ and y+ side. Coordinates are the server's.</summary>
    public readonly record struct Corner(long X, long Y, long Z);

    /// <param name="Wall">One of the walls that meet or end there.</param>
    public readonly record struct Post(Corner At, PrefabCatalogue.Piece Wall);

    private const int AlongX = StructurePieces.EdgeXPlus | StructurePieces.EdgeXMinus;
    private const int AlongY = StructurePieces.EdgeYPlus | StructurePieces.EdgeYMinus;

    public static List<Post> Of(IEnumerable<PrefabCatalogue.Piece> pieces)
    {
      // The directions walls leave each corner in.
      var walls = new Dictionary<Corner, int>();
      var owners = new Dictionary<Corner, PrefabCatalogue.Piece>();
      foreach (var piece in pieces)
      {
        if (piece.Kind != StructurePieces.Wall && piece.Kind != StructurePieces.Doorway)
        {
          continue;
        }

        var (from, to) = EndsOf(piece);
        var direction = StructurePieces.EdgesCrossedBy(to.X - from.X, to.Y - from.Y);
        walls[from] = walls.GetValueOrDefault(from) | direction;
        walls[to] = walls.GetValueOrDefault(to) | StructurePieces.OppositeEdges(direction);
        owners[from] = piece;
        owners[to] = piece;
      }

      var posts = new List<Post>();
      foreach (var (corner, directions) in walls)
      {
        if (directions != AlongX && directions != AlongY)
        {
          posts.Add(new Post(corner, owners[corner]));
        }
      }

      return posts;
    }

    /// <summary>The two ends of a wall: the x+ border of its two cells, turned about the middle of the first.</summary>
    public static (Corner From, Corner To) EndsOf(PrefabCatalogue.Piece wall) => (((wall.Turns % 4) + 4) % 4) switch
    {
      0 => (new Corner(wall.X + 1, wall.Y, wall.Z), new Corner(wall.X + 1, wall.Y + 2, wall.Z)),
      1 => (new Corner(wall.X, wall.Y, wall.Z), new Corner(wall.X + 2, wall.Y, wall.Z)),
      2 => (new Corner(wall.X, wall.Y + 1, wall.Z), new Corner(wall.X, wall.Y - 1, wall.Z)),
      _ => (new Corner(wall.X + 1, wall.Y + 1, wall.Z), new Corner(wall.X - 1, wall.Y + 1, wall.Z))
    };
  }
}
