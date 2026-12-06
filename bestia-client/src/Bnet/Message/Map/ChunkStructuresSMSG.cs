using System;
using System.Collections.Generic;
using BestiaBehemothClient.Game.World;
using Godot;

namespace BestiaBehemothClient.Bnet.Message.Map
{
  /// <summary>
  /// Every building piece whose origin lies in one chunk column. Replaces what the client held for the column.
  /// </summary>
  /// <remarks>
  /// Pieces are chunk data, not server entities, so they arrive apart from <see cref="ChunkStaticEntitiesSMSG"/>.
  /// They are expressed as its entries all the same, because the renderer, the walk cells and the build ghost all
  /// already read a piece that way. <see cref="ChunkStaticEntitiesSMSG.Entry.EntityId"/> is the durable piece id.
  /// </remarks>
  [GlobalClass]
  public partial class ChunkStructuresSMSG : MapSMSG
  {
    public ChunkKey Key { get; private init; }

    public List<ChunkStaticEntitiesSMSG.Entry> Pieces { get; private init; } = new();

    public static ChunkStructuresSMSG FromProto(global::Bnet.ChunkStructuresSMSG proto)
    {
      var pieces = new List<ChunkStaticEntitiesSMSG.Entry>(proto.Pieces.Count);
      foreach (var piece in proto.Pieces)
      {
        pieces.Add(EntryOf(proto.Pos, piece));
      }

      return new ChunkStructuresSMSG { Key = new ChunkKey(proto.Pos.X, proto.Pos.Y, proto.Pos.Z), Pieces = pieces };
    }

    /// <summary>One piece as a static entry, its position expanded to world voxels like the static batch does.</summary>
    public static ChunkStaticEntitiesSMSG.Entry EntryOf(global::Bnet.ChunkPos pos, global::Bnet.StructurePiece piece)
    {
      return new ChunkStaticEntitiesSMSG.Entry
      {
        EntityId = (long)piece.PieceId,
        Kind = (int)piece.Kind,
        Position = new Vector3I(
          pos.X * WorldLayout.ChunkSize + (int)piece.LocalX,
          piece.Z,
          pos.Y * WorldLayout.ChunkSize + (int)piece.LocalY
        ),
        Yaw = (float)(piece.Turns * Math.PI / 2),
        OwnerMasterId = (long)piece.OwnerMasterId,
        Growth = global::Bnet.GrowthStage.Grown
      };
    }

    public override string ToString() => $"ChunkStructuresSMSG({Key}, {Pieces.Count} pieces)";
  }
}
