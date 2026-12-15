using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Postal
{
  /// <summary>Sends the items as one parcel.</summary>
  [Godot.GlobalClass]
  public partial class SendParcelCMSG : ICMSG
  {
    public ulong PostmasterEntityId { get; set; }
    public string RecipientName { get; set; } = "";

    /// <summary>The bag's player item ids, each with its amount at the same index in <see cref="Amounts"/>.</summary>
    public Godot.Collections.Array<long> PlayerItemIds { get; set; } = [];
    public Godot.Collections.Array<int> Amounts { get; set; } = [];

    /// <summary>Never with a player courier, so it cannot be robbed.</summary>
    public bool CoachOnly { get; set; }

    /// <summary>Gold sent along as a post note. Alone it goes by pigeon at once.</summary>
    public long Gold { get; set; }

    /// <summary>Cash on delivery: the recipient pays it before the first item.</summary>
    public long CodPrice { get; set; }

    public override Envelope ToEnvelope()
    {
      var send = new global::Protocol.SendParcelCMSG
      {
        PostmasterEntityId = PostmasterEntityId,
        RecipientName = RecipientName,
        CoachOnly = CoachOnly,
        Gold = Gold,
        CodPrice = CodPrice
      };
      send.Items.AddRange(ParcelItems.Of(PlayerItemIds, Amounts));
      return new Envelope { SendParcel = send };
    }
  }
}
