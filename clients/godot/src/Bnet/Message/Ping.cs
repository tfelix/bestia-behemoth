using Protocol;

namespace BestiaBehemothClient.Bnet.Message
{
  [Godot.GlobalClass]
  public partial class Ping : ICMSG
  {

    public override Envelope ToEnvelope()
    {
      var ping = new global::Protocol.Ping();

      return new Envelope
      {
        Ping = ping
      };
    }
  }
}