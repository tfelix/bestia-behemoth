using Godot;

namespace BestiaBehemothClient.Bnet.Message
{
  /// <summary>
  /// A message about this player's guild. A marker, like <see cref="PartySMSG"/>, so one
  /// <c>ConnectionManager.on(GuildSMSG)</c> subscribes to the whole family. <c>[GlobalClass]</c> so GDScript can name it.
  /// </summary>
  [GlobalClass]
  public abstract partial class GuildSMSG : ISMSG
  {
  }
}
