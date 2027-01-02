using Godot;

namespace BestiaBehemothClient.Bnet.Message.Entity
{
  /// <summary>An entity hammers away at a construction site or a damaged structure, until <see cref="Removed"/>.</summary>
  [GlobalClass]
  public partial class BuilderComponentSMSG : EntitySMSG
  {
    /// <summary>What it works on.</summary>
    [Export] public long TargetEntityId { get; set; }

    [Export] public bool Removed { get; set; }

    public static BuilderComponentSMSG FromProto(ulong entityId, global::Protocol.BuilderComponentSMSG proto)
    {
      return new BuilderComponentSMSG
      {
        EntityId = entityId, TargetEntityId = (long)proto.TargetEntityId, Removed = proto.Removed
      };
    }

    public override string ToString()
    {
      return $"BuilderComponentSMSG(EntityId={EntityId}, TargetEntityId={TargetEntityId}, Removed={Removed})";
    }
  }
}
