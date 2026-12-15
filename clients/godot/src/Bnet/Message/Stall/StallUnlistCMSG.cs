using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Stall
{
  /// <summary>The seller takes an offer back into their bag.</summary>
  [Godot.GlobalClass]
  public partial class StallUnlistCMSG : ICMSG
  {
    public ulong StallEntityId { get; set; }

    public ulong ListingId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        StallUnlist = new global::Protocol.StallUnlistCMSG { StallEntityId = StallEntityId, ListingId = ListingId }
      };
    }
  }
}
