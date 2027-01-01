using Godot;
using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.Diagnostics;
using Protocol;

namespace BestiaBehemothClient.Bnet.Message
{
  public enum ConnectionStatus
  {
    Disconnected,
    Connected,

    Connecting
  }

  /// <summary>
  /// Socket node which keeps the connection to a zone, over the <see cref="IZoneTransport"/> it connected with.
  /// Receives and buffers incoming messages to emit them and also sends protobuf messages to the zone.
  /// </summary>
  [GlobalClass]
  public partial class BnetSocket : Node
  {
    [Export]
    public string ServerName { get; set; } = "localhost";

    [Export]
    public int Port { get; set; } = 8090;

    /// Whether the zone speaks TLS. Without it the login token and all play cross the network readable.
    [Export]
    public bool UseTls { get; set; } = true;

    /// How much the network log says: <c>off</c>, <c>summary</c> or <c>detail</c>. See
    /// <see cref="NetLog"/>.
    [Export]
    public string NetLogMode { get; set; } = "summary";

    /// Which message types <c>detail</c> covers. See <see cref="MessageFilter"/>.
    [Export]
    public string[] NetLogFilter { get; set; } = Array.Empty<string>();

    [Signal]
    public delegate void MessageReceivedEventHandler(ISMSG message);

    [Signal]
    public delegate void ConnectionStatusChangedEventHandler(ConnectionStatus status);

    private ConcurrentQueue<(Envelope Envelope, double ReceivedAt)> _messageQueue;
    private readonly ServerClock _serverClock = new();

    /// <summary>
    /// The state batch being handed out, standing on its next message, or null. A long one goes on in the next frame,
    /// ahead of the queue.
    /// </summary>
    private IEnumerator<Entity.EntitySMSG> _batch;
    private double _batchReceivedAt;

    /// <summary>How long the last frame handed out messages.</summary>
    private double _handedOutMillis;
    private readonly object _connectionLock = new();
    private ConnectionStatus _currentStatus = ConnectionStatus.Disconnected;
    private volatile IZoneTransport _transport;

    /// <summary>What the server named when it last closed this connection, or empty if it named nothing.</summary>
    public string LastDisconnectReason { get; private set; } = "";

    /// <summary>The server tick of the newest entity state received; see <c>StateBatchSMSG.server_tick</c>.</summary>
    public ulong LastServerTick { get; private set; }

    /// <summary>
    /// What the newest entity state describes, in the server's milliseconds; see <c>StateBatchSMSG.server_time_ms</c>.
    /// 0 before the first.
    /// </summary>
    public double LastServerTime { get; private set; }

    /// <summary>The server time to draw other entities at in this frame, or 0 before any is known.</summary>
    public double PlaybackTime() => _serverClock.IsSynced ? _serverClock.PlaybackTime(Now()) : 0;

    private static double Now() => Stopwatch.GetTimestamp() * 1000.0 / Stopwatch.Frequency;

    public override void _Ready()
    {
      _messageQueue = new ConcurrentQueue<(Envelope, double)>();
      foreach (var unrouted in EnvelopeCases.Unrouted(EnvelopeDecoder.RoutedCases))
      {
        GD.PushError($"BnetSocket: the server sends '{unrouted}', which EnvelopeDecoder does not route");
      }
    }

    public override void _Process(double delta)
    {
      NetLog.Tick();

      _transport?.Tick(delta);

      var frameStart = Now();
      HandOutMessages(frameStart, delta * 1000 - _handedOutMillis);
      _handedOutMillis = Now() - frameStart;
    }

    private void HandOutMessages(double frameStart, double drawingMillis)
    {
      bool IsBudgetSpent(double receivedAt)
      {
        var now = Now();
        return now - frameStart > MessageBudget.Millis(drawingMillis, now - receivedAt);
      }

      while (true)
      {
        if (_batch != null)
        {
          if (IsBudgetSpent(_batchReceivedAt))
          {
            break;
          }
          EmitNextEntity();
          continue;
        }

        if (!_messageQueue.TryPeek(out var next) || IsBudgetSpent(next.ReceivedAt))
        {
          break;
        }
        _messageQueue.TryDequeue(out var message);
        var envelope = message.Envelope;
        NetLog.TraceRx(envelope);

        if (envelope.Disconnected != null)
        {
          GD.Print($"Disconnected by server: {envelope.Disconnected.Reason}");
          DisconnectFromServer();
        }
        else if (envelope.StateBatch != null)
        {
          if (envelope.StateBatch.ServerTick != 0)
          {
            LastServerTick = envelope.StateBatch.ServerTick;
          }

          if (envelope.StateBatch.ServerTimeMs != 0)
          {
            LastServerTime = envelope.StateBatch.ServerTimeMs;
            _serverClock.Observe(LastServerTime, message.ReceivedAt);
          }

          _batchReceivedAt = message.ReceivedAt;
          var batch = Entity.StateBatchMessages.Unpack(envelope.StateBatch).GetEnumerator();
          _batch = batch.MoveNext() ? batch : null;
        }
        else
        {
          var msg = EnvelopeDecoder.Decode(envelope);
          if (msg == null)
          {
            GD.PrintErr($"BnetSocket: Envelope message '{envelope.MessageCase}' has no route in EnvelopeDecoder.");
            continue;
          }

          EmitSignal(SignalName.MessageReceived, msg);
        }
      }
    }

    /// <summary>
    /// Hands out what the batch says about its next entity, all at once: no frame may see an entity whose state has
    /// only half arrived.
    /// </summary>
    private void EmitNextEntity()
    {
      // Kept in a local because a handler may drop the connection, and the batch with it.
      var batch = _batch;
      var entityId = batch.Current.EntityId;
      bool hasNext;
      do
      {
        var msg = batch.Current;
        hasNext = batch.MoveNext();
        EmitSignal(SignalName.MessageReceived, msg);
      } while (hasNext && batch.Current.EntityId == entityId);

      if (!hasNext && _batch == batch)
      {
        _batch = null;
      }
    }

    public void SendMessage(ICMSG message)
    {
      var envelope = message.ToEnvelope();
      SendEnvelope(envelope);
    }

    /// <summary>
    /// Connects to the server in a background thread
    /// </summary>
    public Error ConnectToServer() => Connect(new TcpZoneTransport(ServerName, Port, UseTls), $"{ServerName}:{Port}");

    /// <summary>Connects to a zone running in this process instead of a server; see <see cref="ILocalZone"/>.</summary>
    public Error ConnectToLocalZone(ILocalZone zone) => Connect(new LocalZoneTransport(zone), "a local zone");

    private Error Connect(IZoneTransport transport, string zoneName)
    {
      NetLog.SetMode(NetLogMode);
      NetLog.SetFilter(NetLogFilter);

      lock (_connectionLock)
      {
        if (_currentStatus != ConnectionStatus.Disconnected)
        {
          GD.Print("Already connected or connecting");
          return Error.AlreadyInUse;
        }

        GD.Print($"Starting connection to {zoneName}");
        LastDisconnectReason = "";
        LastServerTick = 0;
        LastServerTime = 0;
        _serverClock.Reset();
        _batch = null;
        _messageQueue.Clear();

        // A transport the server closed is still here; it has nothing left to stop.
        _transport?.Close();
        _transport = transport;
        // A transport closed since may still report from its thread: only the current one counts.
        transport.Open(
          envelope => { if (_transport == transport) Deliver(envelope); },
          status => { if (_transport == transport) SetConnectionStatus(status); });

        return Error.Ok;
      }
    }

    /// <summary>Called on the transport's thread; see <see cref="IZoneTransport.Open"/>.</summary>
    private void Deliver(Envelope envelope)
    {
      // Taken here rather than in _Process: the close right behind this envelope can reach the main thread first.
      if (envelope.Disconnected != null)
      {
        LastDisconnectReason = envelope.Disconnected.Reason;
      }

      _messageQueue.Enqueue((envelope, Now()));
      NetLog.NoteQueueDepth(_messageQueue.Count);
    }

    public void DisconnectFromServer()
    {
      lock (_connectionLock)
      {
        var transport = _transport;
        _transport = null;
        SetConnectionStatus(ConnectionStatus.Disconnected);
        transport?.Close();

        GD.Print("Disconnected from server");
      }
    }

    public bool IsConnected() => _currentStatus == ConnectionStatus.Connected && _transport is { IsConnected: true };

    private void SetConnectionStatus(ConnectionStatus newStatus)
    {
      if (_currentStatus != newStatus)
      {
        _currentStatus = newStatus;
        // Emit the signal from the main thread
        CallDeferred(nameof(EmitConnectionStatusChanged));
      }
    }

    private void EmitConnectionStatusChanged()
    {
      EmitSignal(SignalName.ConnectionStatusChanged, (int)_currentStatus);
    }

    private void SendEnvelope(Envelope envelope)
    {
      var transport = _transport;
      if (transport == null)
      {
        GD.PrintErr("Cannot send envelope: not connected to server");
        return;
      }

      transport.Send(envelope);
    }

    public override void _ExitTree()
    {
      DisconnectFromServer();
    }
  }
}
