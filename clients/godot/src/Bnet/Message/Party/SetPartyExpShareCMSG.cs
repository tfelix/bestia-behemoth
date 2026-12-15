using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Party
{
  /// <summary>The party owner picks how kill EXP is shared; every member is sent the new roster.</summary>
  [Godot.GlobalClass]
  public partial class SetPartyExpShareCMSG : ICMSG
  {
    /// <summary>True for Even share, false for Each take.</summary>
    public bool EvenShare { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        SetPartyExpShare = new global::Protocol.SetPartyExpShareCMSG
        {
          ExpShare = EvenShare ? PartyExpShare.EvenShare : PartyExpShare.EachTake
        }
      };
    }
  }
}
