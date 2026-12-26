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

    /// <summary>The ids of the <see cref="Pieces"/> that are walked against but not drawn.</summary>
    public HashSet<long> Unseen { get; private init; } = new();

    /// <summary>A town building to build from its prefab. Global voxel positions; see <c>PrefabCatalogue.Place</c>.</summary>
    public readonly record struct PrefabPlacement(int PrefabId, int Turns, long OriginX, long OriginY, long FloorZ);

    /// <summary>The standing prefab buildings whose centre is in this column.</summary>
    public List<PrefabPlacement> Prefabs { get; private init; } = new();

    public static ChunkStructuresSMSG FromProto(global::Protocol.ChunkStructuresSMSG proto)
    {
      var pieces = new List<ChunkStaticEntitiesSMSG.Entry>(proto.Pieces.Count);
      var unseen = new HashSet<long>();
      foreach (var piece in proto.Pieces)
      {
        pieces.Add(EntryOf(proto.Pos, piece));
        if (piece.Unseen)
        {
          unseen.Add((long)piece.PieceId);
        }
      }

      var prefabs = new List<PrefabPlacement>(proto.Prefabs.Count);
      foreach (var prefab in proto.Prefabs)
      {
        prefabs.Add(PlacementOf(prefab));
      }

      return new ChunkStructuresSMSG
      {
        Key = new ChunkKey(proto.Pos.X, proto.Pos.Y, proto.Pos.Z), Pieces = pieces, Unseen = unseen, Prefabs = prefabs
      };
    }

    public static PrefabPlacement PlacementOf(global::Protocol.PrefabInstance prefab) =>
      new((int)prefab.PrefabId, (int)prefab.Turns, prefab.OriginX, prefab.OriginY, prefab.FloorZ);

    /// <summary>One piece as a static entry, its position expanded to world voxels like the static batch does.</summary>
    public static ChunkStaticEntitiesSMSG.Entry EntryOf(global::Protocol.ChunkPos pos, global::Protocol.StructurePiece piece)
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
        Growth = global::Protocol.GrowthStage.Grown
      };
    }

    public override string ToString() => $"ChunkStructuresSMSG({Key}, {Pieces.Count} pieces, {Prefabs.Count} prefabs)";
  }
}
