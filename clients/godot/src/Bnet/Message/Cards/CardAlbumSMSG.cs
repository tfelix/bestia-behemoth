using Godot;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>What a card album holds, sent when it is opened and after every change.</summary>
  [GlobalClass]
  public partial class CardAlbumSMSG : ISMSG
  {
    [Export] public long AlbumPlayerItemId { get; set; }
    [Export] public int Capacity { get; set; }
    [Export] public Godot.Collections.Array<AlbumCard> Cards { get; set; } = [];

    public static CardAlbumSMSG FromProto(global::Protocol.CardAlbumSMSG proto)
    {
      var msg = new CardAlbumSMSG
      {
        AlbumPlayerItemId = (long)proto.AlbumPlayerItemId,
        Capacity = (int)proto.Capacity,
      };
      foreach (var card in proto.Cards)
      {
        msg.Cards.Add(AlbumCard.FromProto(card));
      }

      return msg;
    }
  }
}
