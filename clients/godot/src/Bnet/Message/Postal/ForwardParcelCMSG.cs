using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Postal
{
  /// <summary>Sends a parcel waiting at another office on to this one; without <see cref="Confirm"/> only quotes it.</summary>
  [Godot.GlobalClass]
  public partial class ForwardParcelCMSG : ICMSG
  {
    public ulong PostmasterEntityId { get; set; }
    public ulong ParcelId { get; set; }
    public bool Confirm { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        ForwardParcel = new global::Protocol.ForwardParcelCMSG
        {
          PostmasterEntityId = PostmasterEntityId, ParcelId = ParcelId, Confirm = Confirm
        }
      };
    }
  }
}
