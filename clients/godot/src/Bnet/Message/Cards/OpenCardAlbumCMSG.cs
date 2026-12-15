using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>Opens a card album the master carries; answered with a <see cref="CardAlbumSMSG"/>.</summary>
  [Godot.GlobalClass]
  public partial class OpenCardAlbumCMSG : ICMSG
  {
    public long AlbumPlayerItemId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        OpenCardAlbum = new global::Protocol.OpenCardAlbumCMSG { AlbumPlayerItemId = (ulong)AlbumPlayerItemId }
      };
    }
  }
}
