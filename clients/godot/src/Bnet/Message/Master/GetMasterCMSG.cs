using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Master
{
  [Godot.GlobalClass]
  public partial class GetMasterCMSG : ICMSG
  {

    public override Envelope ToEnvelope()
    {
      var getMaster = new global::Protocol.GetMasterCMSG();

      return new Envelope
      {
        GetMaster = getMaster
      };
    }
  }
}