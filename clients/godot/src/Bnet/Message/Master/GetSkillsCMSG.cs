using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Master
{
  [Godot.GlobalClass]
  public partial class GetSkillsCMSG : ICMSG
  {

    public override Envelope ToEnvelope()
    {
      var getSkills = new global::Protocol.GetSkillsCMSG();

      return new Envelope
      {
        GetSkills = getSkills
      };
    }
  }
}
