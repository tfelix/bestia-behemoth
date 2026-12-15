using Godot;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>One card in an album, with where it was found when it is known.</summary>
  [GlobalClass]
  public partial class AlbumCard : GodotObject
  {
    [Export] public long UniqueId { get; set; }
    [Export] public int ItemId { get; set; }
    [Export] public bool HasOrigin { get; set; }
    [Export] public string FoundBy { get; set; } = "";
    [Export] public string FoundIn { get; set; } = "";
    [Export] public long FoundAtUnix { get; set; }

    public static AlbumCard FromProto(global::Protocol.CardAlbumSMSG.Types.AlbumCard proto)
    {
      return new AlbumCard
      {
        UniqueId = (long)proto.UniqueId,
        ItemId = (int)proto.ItemId,
        HasOrigin = proto.Origin != null,
        FoundBy = proto.Origin?.FoundBy ?? "",
        FoundIn = proto.Origin?.World ?? "",
        FoundAtUnix = proto.Origin?.FoundAt ?? 0
      };
    }
  }
}
