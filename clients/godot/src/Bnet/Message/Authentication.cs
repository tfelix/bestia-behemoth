using Protocol;

namespace BestiaBehemothClient.Bnet.Message
{
  [Godot.GlobalClass]
  public partial class Authentication : ICMSG
  {
    public string Token { get; set; } = "";
    public string ClientVersion { get; set; } = "";

    public override Envelope ToEnvelope()
    {
      var authentication = new global::Protocol.Authentication
      {
        Token = Token,
        ClientVersion = ClientVersion,
        ProtocolVersion = (uint)global::Protocol.ProtocolVersion.Current
      };

      return new Envelope
      {
        Authentication = authentication
      };
    }
  }
}