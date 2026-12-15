using System;
using Protocol;

namespace BestiaBehemothClient.Bnet.Message
{
  /// <summary>
  /// A zone that runs inside the client, so <see cref="BnetSocket"/> can talk to it instead of a server. Every call
  /// comes from the main thread, as does every <c>deliver</c>.
  /// </summary>
  public interface ILocalZone
  {
    /// <summary>Called once on connect. The zone sends every reply through <paramref name="deliver"/>.</summary>
    void Start(Action<Envelope> deliver);

    void Receive(Envelope envelope);

    /// <summary>Called once per frame, before the socket hands this frame's replies to the game.</summary>
    void Tick(double deltaSeconds);
  }
}
