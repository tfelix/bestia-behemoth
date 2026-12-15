using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Auction
{
  /// <summary>Takes a waiting purchase at the house it waits at.</summary>
  [Godot.GlobalClass]
  public partial class CollectPickupCMSG : ICMSG
  {
    public ulong PickupId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        CollectPickup = new global::Protocol.CollectPickupCMSG
        {
          PickupId = PickupId
        }
      };
    }
  }
}
