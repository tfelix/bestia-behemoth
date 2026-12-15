using Godot;

namespace BestiaBehemothClient.Bnet.Message
{
  /// <summary>
  /// A message about this player's party. A marker, like <see cref="MapSMSG"/>, so one
  /// <c>ConnectionManager.on(PartySMSG)</c> subscribes to the whole family. <c>[GlobalClass]</c> so GDScript can name it.
  /// </summary>
  [GlobalClass]
  public abstract partial class PartySMSG : ISMSG
  {
  }
}
