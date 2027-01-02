using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Bnet.Message.Map;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Game.World.Mesh;
using BestiaBehemothClient.Game.World.Prefabs;
using Godot;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  /// <summary>A building gets wet outside and stays dry inside.</summary>
  public class PieceSkyTest
  {
    private const int Cottage = 1;
    private const int House = 2;

    private static readonly Color Open = new(1f, 1f, 1f);
    private static readonly Color Covered = new(0f, 0f, 0f, 0f);

    // The x+ half of a wall is its outside: quarters 1 and 3.
    private static readonly Color OpenOutside = new(0f, 1f, 0f);

    [Theory]
    [InlineData(Cottage, 0)]
    [InlineData(Cottage, 1)]
    [InlineData(Cottage, 2)]
    [InlineData(Cottage, 3)]
    [InlineData(House, 0)]
    [InlineData(House, 1)]
    public void AHousesWallsAreWetOnTheOutsideOnly(int prefab, int turns)
    {
      var pieces = Placed(prefab, turns);
      var cells = CellsOf(pieces);

      var walls = pieces.Where(p => p.Kind is StructurePieces.Wall or StructurePieces.Doorway).ToList();

      Assert.NotEmpty(walls);
      Assert.All(walls, wall => Assert.Equal(OpenOutside, SkyOf(cells, wall)));
    }

    [Fact]
    public void AHousesFloorsAndStairsAreDryAndItsRoofIsNot()
    {
      var pieces = Placed(House, turns: 0);
      var cells = CellsOf(pieces);

      Assert.All(
        pieces.Where(p => p.Kind is StructurePieces.Floor or StructurePieces.Stairs),
        piece => Assert.Equal(Covered, SkyOf(cells, piece)));
      Assert.All(
        pieces.Where(p => p.Kind == StructurePieces.Roof), piece => Assert.Equal(Open, SkyOf(cells, piece)));
    }

    [Fact]
    public void ACornerPostIsDryInItsInnerQuarterOnly()
    {
      var pieces = Placed(Cottage, turns: 0);
      var cells = CellsOf(pieces);

      foreach (var post in WallPosts.Of(pieces))
      {
        var at = new Transform3D(Basis.Identity, new Vector3(post.At.X, post.At.Z, post.At.Y));
        var sky = PieceSky.Of(cells, StructurePieceModels.Post, at, voxelSize: 1f);

        Assert.Equal(3f, sky.R + sky.G + sky.B + sky.A);
      }
    }

    [Theory]
    [InlineData(StructurePieces.Wall)]
    [InlineData(StructurePieces.Floor)]
    [InlineData(StructurePieces.Stairs)]
    public void APieceOnItsOwnIsInTheOpen(int kind)
    {
      var piece = new PrefabCatalogue.Piece(kind, 5, 5, 40, 2);

      Assert.Equal(Open, SkyOf(CellsOf(new List<PrefabCatalogue.Piece> { piece }), piece));
    }

    private static List<PrefabCatalogue.Piece> Placed(int id, int turns)
    {
      Assert.True(ShippedPrefabs.Catalogue.TryGet(id, out var prefab));

      return PrefabCatalogue.Place(prefab, 15, 15, 40, turns).ToList();
    }

    private static StructureCells CellsOf(IEnumerable<PrefabCatalogue.Piece> pieces)
    {
      var cells = new StructureCells();
      cells.ReplaceColumn(new ChunkKey(0, 0, 0), pieces.Select((piece, index) => new ChunkStaticEntitiesSMSG.Entry
      {
        EntityId = index + 1,
        Kind = piece.Kind,
        Position = new Vector3I((int)piece.X, (int)piece.Z, (int)piece.Y),
        Yaw = piece.Turns * Mathf.Pi / 2f
      }));

      return cells;
    }

    private static Color SkyOf(StructureCells cells, PrefabCatalogue.Piece piece)
    {
      var at = StructurePieceVisual.TransformOf(piece.X, piece.Y, piece.Z, piece.Turns * Mathf.Pi / 2f, voxelSize: 1f);

      return PieceSky.Of(cells, StructurePieceModels.ModelOf(piece.Kind, piece.Variant), at, voxelSize: 1f);
    }
  }
}
