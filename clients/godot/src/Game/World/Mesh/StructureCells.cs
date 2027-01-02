using System.Collections.Generic;
using BestiaBehemothClient.Bnet.Message.Map;

namespace BestiaBehemothClient.Game.World.Mesh
{
  /// <summary>
  /// The cells of the building pieces this client holds, for <see cref="WalkRules"/>: the client's side of the
  /// server's <c>StructureCellIndex</c>.
  /// </summary>
  /// <remarks>
  /// Filled from the static entity batches, which are the whole truth about a column, so a column's pieces are
  /// replaced rather than merged. A piece can fill cells outside its own column, so cells are kept by world
  /// position with the pieces that fill them.
  /// </remarks>
  public sealed class StructureCells
  {
    private readonly record struct Position(long X, long Y, long Z);

    private readonly Dictionary<ChunkKey, List<long>> _piecesByColumn = new();
    /// <param name="Base">The lowest voxel the piece fills or walls.</param>
    private readonly record struct Piece(int Kind, long Base, List<StructurePieces.Cell> Cells);

    private readonly Dictionary<long, Piece> _pieces = new();
    private readonly Dictionary<Position, List<long>> _piecesByCell = new();
    private readonly Dictionary<Position, (int Fill, int Edges, int Frames)> _merged = new();

    public int PieceCount => _pieces.Count;

    /// <summary>Puts a column's pieces in, replacing those it had.</summary>
    public void ReplaceColumn(ChunkKey column, IEnumerable<ChunkStaticEntitiesSMSG.Entry> entries)
    {
      DropColumn(column);

      var pieces = new List<long>();
      foreach (var entry in entries)
      {
        if (!StructurePieces.IsPiece(entry.Kind))
        {
          continue;
        }

        // Entry.Position is in Godot's axis order: its z is the server's y, and its y is up.
        var cells = StructurePieces.Rasterize(
          entry.Kind, entry.Position.X, entry.Position.Z, entry.Position.Y, StructurePieces.QuarterTurnsOf(entry.Yaw));
        Add(entry.EntityId, new Piece(entry.Kind, entry.Position.Y, cells));
        pieces.Add(entry.EntityId);
      }

      if (pieces.Count > 0)
      {
        _piecesByColumn[column] = pieces;
      }
    }

    public void DropColumn(ChunkKey column)
    {
      if (!_piecesByColumn.Remove(column, out var pieces))
      {
        return;
      }

      foreach (var piece in pieces)
      {
        RemovePiece(piece);
      }
    }

    /// <summary>Takes one piece out. Safe to call for an id that is not a piece.</summary>
    public void Remove(ChunkKey column, long entityId)
    {
      if (_piecesByColumn.TryGetValue(column, out var pieces))
      {
        pieces.Remove(entityId);
      }

      RemovePiece(entityId);
    }

    public void Clear()
    {
      _piecesByColumn.Clear();
      _pieces.Clear();
      _piecesByCell.Clear();
      _merged.Clear();
    }

    /// <summary>How full a cell is from the bottom up, 0 to 255; 0 where nothing is built.</summary>
    public int FillAt(long x, long y, long z) => _merged.TryGetValue(new Position(x, y, z), out var cell) ? cell.Fill : 0;

    /// <summary>Whether any piece fills the cell or has a wall on its border.</summary>
    public bool IsBuilt(long x, long y, long z) => _merged.ContainsKey(new Position(x, y, z));

    /// <summary>The walls on a cell's borders, as <c>StructurePieces.Edge*</c> bits.</summary>
    public int EdgesAt(long x, long y, long z) => _merged.TryGetValue(new Position(x, y, z), out var cell) ? cell.Edges : 0;

    /// <summary>The open door frames on a cell's borders, as <c>StructurePieces.Edge*</c> bits.</summary>
    public int FramesAt(long x, long y, long z) => _merged.TryGetValue(new Position(x, y, z), out var cell) ? cell.Frames : 0;

    /// <summary>
    /// Whether a built floor or roof is over someone whose feet are in voxel <paramref name="feet"/>: a filled cell from
    /// head height up to <see cref="RoofReach"/> above the feet. The server's <c>RoofQuery</c> rule, which decides
    /// shelter from the weather, so the client opens a building where the server calls it indoors.
    /// </summary>
    public bool HasRoofOver(long x, long y, long feet)
    {
      for (var above = HeadClearance; above <= RoofReach; above++)
      {
        if (FillAt(x, y, feet + above) > 0)
        {
          return true;
        }
      }

      return false;
    }

    /// <summary>
    /// The top of what is built straight onto the ground, a floor or a step of stairs, or <c>NaN</c> where nothing is.
    /// <paramref name="feet"/> is the voxel the feet of someone standing on the bare ground would be in.
    /// </summary>
    public double FloorTopOn(long x, long y, long feet)
    {
      var fill = FillAt(x, y, feet);
      if (fill == 0)
      {
        return double.NaN;
      }

      var z = feet;
      while (fill == 255 && FillAt(x, y, z + 1) > 0)
      {
        z++;
        fill = FillAt(x, y, z);
      }

      return z + fill / 255.0;
    }

    /// <summary>The voxel the piece that fills a cell was placed in, which is the cell's own for all but stairs.</summary>
    public long BaseOf(long x, long y, long z) => FillerOf(x, y, z)?.Base ?? z;

    /// <summary>The voxel the stairs filling a cell stand in, or null where no stairs are.</summary>
    public long? StairsFootAt(long x, long y, long z) =>
      FillerOf(x, y, z) is { Kind: StructurePieces.Stairs } stairs ? stairs.Base : null;

    private Piece? FillerOf(long x, long y, long z)
    {
      var at = new Position(x, y, z);
      if (!_piecesByCell.TryGetValue(at, out var pieces))
      {
        return null;
      }

      foreach (var id in pieces)
      {
        var piece = _pieces[id];
        if (piece.Cells.Exists(cell => cell.Fill > 0 && cell.X == x && cell.Y == y && cell.Z == z))
        {
          return piece;
        }
      }

      return null;
    }

    /// <summary>Voxels a body fills from its feet up: a cell lower than this is the floor stood on, not a roof.</summary>
    public const int HeadClearance = 2;

    /// <summary>How far up a roof still counts: the server's <c>Roofs.REACH_METRES</c>.</summary>
    private const int RoofReach = 7;

    private void Add(long id, Piece piece)
    {
      _pieces[id] = piece;
      foreach (var cell in piece.Cells)
      {
        var at = new Position(cell.X, cell.Y, cell.Z);
        if (!_piecesByCell.TryGetValue(at, out var pieces))
        {
          pieces = new List<long>();
          _piecesByCell[at] = pieces;
        }

        pieces.Add(id);
        Merge(at);
      }
    }

    private void RemovePiece(long piece)
    {
      if (!_pieces.Remove(piece, out var removed))
      {
        return;
      }

      foreach (var cell in removed.Cells)
      {
        var at = new Position(cell.X, cell.Y, cell.Z);
        var pieces = _piecesByCell[at];
        pieces.Remove(piece);
        if (pieces.Count == 0)
        {
          _piecesByCell.Remove(at);
        }

        Merge(at);
      }
    }

    /// <summary>Two pieces in one cell share it, as on the server: the fuller fill wins, walls and frames add up.</summary>
    private void Merge(Position at)
    {
      if (!_piecesByCell.TryGetValue(at, out var pieces))
      {
        _merged.Remove(at);
        return;
      }

      var fill = 0;
      var edges = 0;
      var frames = 0;
      foreach (var piece in pieces)
      {
        foreach (var cell in _pieces[piece].Cells)
        {
          if (cell.X != at.X || cell.Y != at.Y || cell.Z != at.Z)
          {
            continue;
          }

          fill = System.Math.Max(fill, cell.Fill);
          edges |= cell.Edges;
          frames |= cell.Frames;
        }
      }

      _merged[at] = (fill, edges, frames);
    }
  }
}
