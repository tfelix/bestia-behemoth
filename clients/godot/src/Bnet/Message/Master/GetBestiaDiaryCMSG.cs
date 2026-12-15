using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Master
{
  /// <summary>Asks for the diary of the selected master's bestias.</summary>
  [Godot.GlobalClass]
  public partial class GetBestiaDiaryCMSG : ICMSG
  {
    public override Envelope ToEnvelope()
    {
      return new Envelope { GetBestiaDiary = new global::Protocol.GetBestiaDiaryCMSG() };
    }
  }
}
