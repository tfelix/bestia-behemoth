using System;
using Protocol;

namespace BestiaBehemothClient.Bnet.Message
{
  /// <summary>Hands envelopes straight to a zone running in this process, such as the intro's.</summary>
  public sealed class LocalZoneTransport : IZoneTransport
  {
    private readonly ILocalZone _zone;
    private bool _open;

    public LocalZoneTransport(ILocalZone zone)
    {
      _zone = zone;
    }

    public bool IsConnected => _open;

    public void Open(Action<Envelope> received, Action<ConnectionStatus> statusChanged)
    {
      _zone.Start(received);
      _open = true;
      statusChanged(ConnectionStatus.Connected);
    }

    public void Send(Envelope envelope)
    {
      NetLog.TraceTx(envelope);
      _zone.Receive(envelope);
    }

    public void Tick(double deltaSeconds) => _zone.Tick(deltaSeconds);

    public void Close() => _open = false;
  }
}
