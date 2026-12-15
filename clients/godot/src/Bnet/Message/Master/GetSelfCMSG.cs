using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Master
{
  public partial class GetSelfCMSG : ICMSG
  {

    public override Envelope ToEnvelope()
    {
      var getSelf = new global::Protocol.GetSelfCMSG();

      return new Envelope
      {
        GetSelf = getSelf
      };
    }
  }
}