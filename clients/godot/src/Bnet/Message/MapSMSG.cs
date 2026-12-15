using Godot;

namespace BestiaBehemothClient.Bnet.Message
{
  /// <summary>
  /// A message about the world's terrain, handled by <c>ChunkStreamManager</c> rather than by
  /// <c>ConnectionManager</c>.
  /// </summary>
  /// <remarks>
  /// A marker with no members, and it exists for exactly one reason: <c>BnetSocket.MessageReceived</c> is a
  /// signal, so every subscriber sees every message. <c>ChunkStreamManager</c> subscribes to it in code while
  /// <c>ConnectionManager</c> routes the same messages to its own subscribers and, with the detailed net log on,
  /// reports those that have none. One common base lets it skip the whole terrain family instead of reporting
  /// traffic that was in fact handled perfectly.
  ///
  /// <para>
  /// <c>[GlobalClass]</c> so GDScript can name the type in an <c>is</c> test.
  /// </para>
  /// </remarks>
  [GlobalClass]
  public abstract partial class MapSMSG : ISMSG
  {
  }
}
