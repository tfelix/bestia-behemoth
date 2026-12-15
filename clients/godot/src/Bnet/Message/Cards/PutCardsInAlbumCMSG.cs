using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>Moves cards from the bag into a card album.</summary>
  [Godot.GlobalClass]
  public partial class PutCardsInAlbumCMSG : ICMSG
  {
    public long AlbumPlayerItemId { get; set; }

    public Godot.Collections.Array<long> CardPlayerItemIds { get; set; } = [];

    public override Envelope ToEnvelope()
    {
      var put = new global::Protocol.PutCardsInAlbumCMSG { AlbumPlayerItemId = (ulong)AlbumPlayerItemId };
      foreach (var cardId in CardPlayerItemIds)
      {
        put.CardPlayerItemIds.Add((ulong)cardId);
      }

      return new Envelope { PutCardsInAlbum = put };
    }
  }
}
