using System;
using Protocol;

namespace BestiaBehemothClient.Bnet.Message
{
  /// <summary>
  /// How <see cref="BnetSocket"/> reaches a zone. The socket decodes, logs and signals what arrives; a transport only
  /// carries envelopes.
  /// </summary>
  public interface IZoneTransport
  {
    /// <summary>
    /// Starts connecting. Both callbacks may come from any thread: <paramref name="received"/> for each envelope the
    /// zone sends, <paramref name="statusChanged"/> as the connection comes up or goes down.
    /// </summary>
    void Open(Action<Envelope> received, Action<ConnectionStatus> statusChanged);

    void Send(Envelope envelope);

    /// <summary>Called once per frame on the main thread, before the socket hands this frame's envelopes on.</summary>
    void Tick(double deltaSeconds);

    bool IsConnected { get; }

    void Close();
  }
}
