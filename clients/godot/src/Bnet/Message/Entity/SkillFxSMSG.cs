using Godot;

namespace BestiaBehemothClient.Bnet.Message.Entity
{
  /// <summary>
  /// Asks for a skill to be drawn. <see cref="EntitySMSG.EntityId"/> is who cast it; what it does to anyone
  /// arrives in other messages.
  /// </summary>
  [GlobalClass]
  public partial class SkillFxSMSG : EntitySMSG
  {
    [Export] public int SkillId { get; set; }
    [Export] public uint SkillLevel { get; set; }

    /// <summary>Who the skill lands on, which may be the caster itself; 0 for a place.</summary>
    [Export] public ulong TargetEntityId { get; set; }

    /// <summary>The tile it lands on, in scene axes: the caster's own for a skill cast on or around itself.</summary>
    [Export] public Vector3 At { get; set; }

    /// <summary>
    /// False once per cast, as it takes effect and ahead of its damage. True for each strike of a skill that
    /// keeps acting: a channel's beat, or a meteor of a storm.
    /// </summary>
    [Export] public bool IsStrike { get; set; }

    public SkillFxSMSG()
    {
    }

    public static SkillFxSMSG FromProto(global::Protocol.SkillFxSMSG skillFx)
    {
      return new SkillFxSMSG()
      {
        EntityId = skillFx.SourceEntityId,
        SkillId = (int)skillFx.SkillId,
        SkillLevel = skillFx.SkillLevel,
        TargetEntityId = skillFx.TargetEntityId,
        // The wire's z is the height, which is y in the scene.
        At = new Vector3(skillFx.At.X, skillFx.At.Z, skillFx.At.Y),
        IsStrike = skillFx.Moment == global::Protocol.SkillFxMoment.SkillStruck
      };
    }

    public override string ToString()
    {
      return $"SkillFxSMSG(EntityId={EntityId}, SkillId={SkillId}, SkillLevel={SkillLevel}, TargetEntityId={TargetEntityId}, At={At}, IsStrike={IsStrike})";
    }
  }
}
