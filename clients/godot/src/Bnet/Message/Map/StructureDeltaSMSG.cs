using System.Collections.Generic;
using BestiaBehemothClient.Game.World;
using Godot;

namespace BestiaBehemothClient.Bnet.Message.Map
{
  /// <summary>One tick's changes to the building pieces of one chunk column.</summary>
  [GlobalClass]
  public partial class StructureDeltaSMSG : MapSMSG
  {
    /// <param name="Dealt">health taken off this tick, for the number floated over the piece</param>
    public readonly record struct Damage(long PieceId, int MissingPermille, int Dealt);

    public ChunkKey Key { get; private init; }

    public List<ChunkStaticEntitiesSMSG.Entry> Added { get; private init; } = new();

    public List<long> Removed { get; private init; } = new();

    public List<Damage> Damaged { get; private init; } = new();

    public static StructureDeltaSMSG FromProto(global::Protocol.StructureDeltaSMSG proto)
    {
      var added = new List<ChunkStaticEntitiesSMSG.Entry>(proto.Added.Count);
      foreach (var piece in proto.Added)
      {
        added.Add(ChunkStructuresSMSG.EntryOf(proto.Pos, piece));
      }

      var removed = new List<long>(proto.Removed.Count);
      foreach (var id in proto.Removed)
      {
        removed.Add((long)id);
      }

      var damaged = new List<Damage>(proto.Damaged.Count);
      foreach (var damage in proto.Damaged)
      {
        damaged.Add(new Damage((long)damage.PieceId, (int)damage.MissingPermille, (int)damage.Dealt));
      }

      return new StructureDeltaSMSG
      {
        Key = new ChunkKey(proto.Pos.X, proto.Pos.Y, proto.Pos.Z),
        Added = added,
        Removed = removed,
        Damaged = damaged
      };
    }

    public override string ToString() =>
      $"StructureDeltaSMSG({Key}, +{Added.Count} -{Removed.Count} ~{Damaged.Count})";
  }
}
