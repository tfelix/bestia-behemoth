using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Postal
{
  /// <summary>Weighs a parcel and asks its fee and latest arrival time.</summary>
  [Godot.GlobalClass]
  public partial class QuoteParcelCMSG : ICMSG
  {
    public ulong PostmasterEntityId { get; set; }
    public string RecipientName { get; set; } = "";

    /// <summary>The bag's player item ids, each with its amount at the same index in <see cref="Amounts"/>.</summary>
    public Godot.Collections.Array<long> PlayerItemIds { get; set; } = [];
    public Godot.Collections.Array<int> Amounts { get; set; } = [];

    public long Gold { get; set; }

    public override Envelope ToEnvelope()
    {
      var quote = new global::Protocol.QuoteParcelCMSG
      {
        PostmasterEntityId = PostmasterEntityId, RecipientName = RecipientName, Gold = Gold
      };
      quote.Items.AddRange(ParcelItems.Of(PlayerItemIds, Amounts));
      return new Envelope { QuoteParcel = quote };
    }
  }
}
