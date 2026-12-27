using Godot;

namespace BestiaBehemothClient.Bnet.Message.Entity
{
  /// <summary>
  /// Which client-side catalogue a VisualComponentSMSG's Id points into. Mirrored in GDScript by
  /// Game/Entity/Visual/visual_kind.gd, since an exported C# enum reaches GDScript as a plain int.
  /// </summary>
  public enum VisualKind
  {
    Bestia = 0,
    Item = 1,
    Effect = 2,

    /// <summary>Id is a <c>StaticEntityKind</c> ordinal, resolved through <c>PropAppearance</c>.</summary>
    Structure = 3
  }

  /// <summary>
  /// What an entity looks like: a kind plus an id into the matching client catalogue.
  /// MasterVisualComponentSMSG stays separate because a master carries appearance parameters
  /// rather than a single catalogue id.
  /// </summary>
  [GlobalClass]
  public partial class VisualComponentSMSG : EntitySMSG
  {
    [Export] public VisualKind Kind { get; set; } = VisualKind.Bestia;

    [Export] public ulong VisualId { get; set; } = 0;

    /// <summary>Of the copy an item visual shows; 0 for every other kind.</summary>
    [Export] public uint ItemLevel { get; set; } = 0;

    public static VisualComponentSMSG FromProto(ulong entityId, global::Protocol.VisualComponent protoVisual)
    {
      return new VisualComponentSMSG
      {
        EntityId = entityId,
        Kind = MapKindFromProto(protoVisual.Kind),
        VisualId = protoVisual.Id,
        ItemLevel = protoVisual.ItemLevel
      };
    }

    private static VisualKind MapKindFromProto(global::Protocol.VisualKind protoKind)
    {
      return protoKind switch
      {
        global::Protocol.VisualKind.Bestia => VisualKind.Bestia,
        global::Protocol.VisualKind.Item => VisualKind.Item,
        global::Protocol.VisualKind.Effect => VisualKind.Effect,
        global::Protocol.VisualKind.Structure => VisualKind.Structure,
        _ => VisualKind.Bestia
      };
    }

    public override string ToString()
    {
      return $"VisualComponentSMSG(EntityId={EntityId}, Kind={Kind}, VisualId={VisualId})";
    }
  }
}
