using Godot;

namespace BestiaBehemothClient.Bnet.Message.Entity
{
  /// <summary>
  /// An entity is channelling a skill. Broadcast to everyone in range so bystanders see the cast bar
  /// too. Re-sent while the cast runs; the client interpolates RemainingSeconds locally in between.
  /// The end of the cast arrives as this same message with Removed = true, and Completed says how it ended.
  /// </summary>
  [GlobalClass]
  public partial class CastingComponentSMSG : EntitySMSG
  {
    [Export] public float RemainingSeconds { get; set; }
    [Export] public float TotalSeconds { get; set; }
    [Export] public bool Removed { get; set; }

    /// <summary>The skill being cast, 0 for a bar that is no cast, such as a craft's.</summary>
    [Export] public int SkillId { get; set; }

    /// <summary>Whether a removed cast ran to its end rather than being broken off.</summary>
    [Export] public bool Completed { get; set; }

    public static CastingComponentSMSG FromProto(ulong entityId, global::Protocol.CastingComponentSMSG proto)
    {
      return new CastingComponentSMSG()
      {
        EntityId = entityId,
        RemainingSeconds = proto.RemainingSeconds,
        TotalSeconds = proto.TotalSeconds,
        Removed = proto.Removed,
        SkillId = (int)proto.SkillId,
        Completed = proto.Outcome == global::Protocol.CastOutcome.CastCompleted
      };
    }

    public override string ToString()
    {
      return $"CastingComponentSMSG(EntityId={EntityId}, RemainingSeconds={RemainingSeconds}, TotalSeconds={TotalSeconds}, Removed={Removed})";
    }
  }
}
