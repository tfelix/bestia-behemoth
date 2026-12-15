using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>Moves cards out of a card album into the bag.</summary>
  [Godot.GlobalClass]
  public partial class TakeCardsFromAlbumCMSG : ICMSG
  {
    public long AlbumPlayerItemId { get; set; }

    public Godot.Collections.Array<long> CardUniqueIds { get; set; } = [];

    public override Envelope ToEnvelope()
    {
      var take = new global::Protocol.TakeCardsFromAlbumCMSG { AlbumPlayerItemId = (ulong)AlbumPlayerItemId };
      foreach (var cardId in CardUniqueIds)
      {
        take.CardUniqueIds.Add((ulong)cardId);
      }

      return new Envelope { TakeCardsFromAlbum = take };
    }
  }
}
