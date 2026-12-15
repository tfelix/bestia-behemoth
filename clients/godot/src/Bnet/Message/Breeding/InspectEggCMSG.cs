using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Breeding
{
  /// <summary>Asks what an egg in the master's bag holds. Answered by a BestiaEggSMSG.</summary>
  [Godot.GlobalClass]
  public partial class InspectEggCMSG : ICMSG
  {
    public ulong UniqueId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope { InspectEgg = new global::Protocol.InspectEggCMSG { UniqueId = UniqueId } };
    }
  }
}
