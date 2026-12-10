using System;
using Bnet;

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

    /// <summary>
    /// Whether the zone keeps the player off a tile the walk rules would let them onto, as the intro's story gates do.
    /// The client's walk prediction stops there too, so it never walks steps the zone then takes back.
    /// </summary>
    bool RefusesStepOnto(long x, long y);
  }
}
