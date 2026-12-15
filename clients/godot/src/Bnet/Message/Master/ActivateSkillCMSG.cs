using Protocol;
using Godot;

namespace BestiaBehemothClient.Bnet.Message.Master
{
  /// <summary>
  /// Message to request activation of a learned skill for the account's currently active entity.
  /// </summary>
  [Godot.GlobalClass]
  public partial class ActivateSkillCMSG : ICMSG
  {
    [Export] public ulong AttackId { get; set; }

    [Export] public uint SkillLevel { get; set; }

    [Export] public Vector3 TargetPosition { get; set; }

    [Export] public ulong TargetEntityId { get; set; }

    /// <summary>A choice the skill asked for before the cast; the server parses and checks it.</summary>
    [Export] public long[] Args { get; set; } = [];

    public ActivateSkillCMSG()
    {
    }

    public override Envelope ToEnvelope()
    {
      var activateSkillCmsg = new global::Protocol.ActivateSkillCMSG
      {
        AttackId = AttackId,
        SkillLevel = SkillLevel,
        TargetPosition = Vec3Convert.ToProto(TargetPosition),
        TargetEntityId = TargetEntityId
      };
      activateSkillCmsg.Args.AddRange(Args);

      return new Envelope
      {
        ActivateSkill = activateSkillCmsg
      };
    }
  }
}
