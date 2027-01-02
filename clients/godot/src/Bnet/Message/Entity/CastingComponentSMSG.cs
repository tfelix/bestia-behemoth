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

    /// <summary>The ground the cast is about to hit, null when it hits no area.</summary>
    public SkillArea Area { get; set; }

    /// <summary>The name of the work the bar stands for, as <c>EntityWork</c> knows it; empty for none.</summary>
    [Export] public string Work { get; set; } = "";

    /// <summary>
    /// The tile <see cref="Area"/> is aimed at; zero when it lies around the caster. With <see cref="Work"/>, the
    /// voxel or the station worked at.
    /// </summary>
    [Export] public Vector3 TargetPosition { get; set; }

    [Export] public bool HasTarget { get; set; }

    /// <summary>Whether the finished work has laid open a treasure.</summary>
    [Export] public bool FoundTreasure { get; set; }

    /// <summary>The name a kind of work has in GDScript, empty for none.</summary>
    public static string NameOf(global::Protocol.CastWork work) =>
      work == global::Protocol.CastWork.None ? "" : work.ToString().ToLowerInvariant();

    public static CastingComponentSMSG FromProto(ulong entityId, global::Protocol.CastingComponentSMSG proto)
    {
      var target = proto.TargetPosition;

      return new CastingComponentSMSG()
      {
        EntityId = entityId,
        RemainingSeconds = proto.RemainingSeconds,
        TotalSeconds = proto.TotalSeconds,
        Removed = proto.Removed,
        SkillId = (int)proto.SkillId,
        Completed = proto.Outcome == global::Protocol.CastOutcome.CastCompleted,
        Area = SkillArea.FromProto(proto.Area),
        Work = NameOf(proto.Work),
        // Server z-up to Godot y-up.
        TargetPosition = target != null ? new Vector3(target.X, target.Z, target.Y) : Vector3.Zero,
        HasTarget = target != null,
        FoundTreasure = proto.FoundTreasure
      };
    }

    public override string ToString()
    {
      return $"CastingComponentSMSG(EntityId={EntityId}, RemainingSeconds={RemainingSeconds}, TotalSeconds={TotalSeconds}, Removed={Removed})";
    }
  }
}
