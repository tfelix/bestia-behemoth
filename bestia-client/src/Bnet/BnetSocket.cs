using Godot;
using System;
using System.Collections.Concurrent;
using System.Net.Sockets;
using System.Threading;
using System.IO;
using Bnet;
using Google.Protobuf;

namespace BestiaBehemothClient.Bnet.Message
{
  public enum ConnectionStatus
  {
    Disconnected,
    Connected,

    Connecting
  }

  /// <summary>
  /// Socket node which keeps the connection to the Bestia Behemoth server.
  /// Receives and buffers incoming messages to emit them and also sends protobuf messages to the server.
  /// </summary>
  [GlobalClass]
  public partial class BnetSocket : Node
  {
    [Export]
    public string ServerName { get; set; } = "localhost";

    [Export]
    public int Port { get; set; } = 8090;

    /// How much the network log says: <c>off</c>, <c>summary</c> or <c>detail</c>. See
    /// <see cref="NetLog"/>.
    [Export]
    public string NetLogMode { get; set; } = "summary";

    /// Which message types <c>detail</c> covers. See <see cref="MessageFilter"/>.
    [Export]
    public string[] NetLogFilter { get; set; } = Array.Empty<string>();

    /// <summary>
    /// Largest inbound frame accepted, matching <c>SocketServer.MAX_FRAME_LENGTH</c> on the server.
    /// </summary>
    /// <remarks>
    /// The two must stay in step. The server refuses anything larger inbound and never frames anything larger
    /// outbound, so a frame over this size cannot be legitimate.
    /// </remarks>
    private const int MaxFrameLength = 1048576;

    [Signal]
    public delegate void MessageReceivedEventHandler(ISMSG message);

    [Signal]
    public delegate void ConnectionStatusChangedEventHandler(ConnectionStatus status);

    private TcpClient _tcpClient;
    private NetworkStream _networkStream;
    private ConcurrentQueue<Envelope> _messageQueue;
    private Thread _socketThread;
    private volatile bool _shouldStop = false;
    private readonly object _connectionLock = new();
    private ConnectionStatus _currentStatus = ConnectionStatus.Disconnected;
    private ILocalZone _localZone;

    /// <summary>What the server named when it last closed this connection, or empty if it named nothing.</summary>
    public string LastDisconnectReason { get; private set; } = "";

    /// <summary>The server tick of the newest entity state received; see <c>StateBatchSMSG.server_tick</c>.</summary>
    public ulong LastServerTick { get; private set; }

    public override void _Ready()
    {
      _messageQueue = new ConcurrentQueue<Envelope>();
      foreach (var unrouted in EnvelopeCases.Unrouted(EnvelopeDecoder.RoutedCases))
      {
        GD.PushError($"BnetSocket: the server sends '{unrouted}', which EnvelopeDecoder does not route");
      }
    }

    public override void _Process(double delta)
    {
      NetLog.Tick();

      _localZone?.Tick(delta);

      // Process any complete messages from the queue
      while (_messageQueue.TryDequeue(out Envelope envelope))
      {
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

          foreach (var msg in Entity.StateBatchMessages.Unpack(envelope.StateBatch))
          {
            EmitSignal(SignalName.MessageReceived, msg);
          }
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

    public void SendMessage(ICMSG message)
    {
      var envelope = message.ToEnvelope();
      SendEnvelope(envelope);
    }

    /// <summary>
    /// Connects to the server in a background thread
    /// </summary>
    public Error ConnectToServer()
    {
      NetLog.SetMode(NetLogMode);
      NetLog.SetFilter(NetLogFilter);

      lock (_connectionLock)
      {
        if (_currentStatus == ConnectionStatus.Connected)
        {
          GD.Print("Already connected to server");
          return Error.AlreadyInUse;
        }

        if (_socketThread != null && _socketThread.IsAlive)
        {
          GD.Print("Connection already in progress");
          return Error.AlreadyInUse;
        }

        GD.Print($"Starting connection to {ServerName}:{Port}");
        _shouldStop = false;
        LastDisconnectReason = "";
        LastServerTick = 0;

        SetConnectionStatus(ConnectionStatus.Connecting);

        _socketThread = new Thread(SocketThreadWorker)
        {
          IsBackground = true,
          Name = "BnetSocket"
        };
        _socketThread.Start();

        return Error.Ok;
      }
    }

    /// <summary>Connects to a zone running in this process instead of a server; see <see cref="ILocalZone"/>.</summary>
    public Error ConnectToLocalZone(ILocalZone zone)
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

        GD.Print("Connecting to a local zone");
        LastDisconnectReason = "";
        LastServerTick = 0;

        _localZone = zone;
        zone.Start(Deliver);
        SetConnectionStatus(ConnectionStatus.Connected);

        return Error.Ok;
      }
    }

    /// <summary>See <see cref="ILocalZone.RefusesStepOnto"/>; false while connected to a server.</summary>
    public bool LocalZoneRefusesStepOnto(long x, long y) => _localZone?.RefusesStepOnto(x, y) ?? false;

    private void Deliver(Envelope envelope)
    {
      if (envelope.Disconnected != null)
      {
        LastDisconnectReason = envelope.Disconnected.Reason;
      }

      _messageQueue.Enqueue(envelope);
    }

    public void DisconnectFromServer()
    {
      lock (_connectionLock)
      {
        _localZone = null;
        _shouldStop = true;
        SetConnectionStatus(ConnectionStatus.Disconnected);

        try
        {
          _networkStream?.Close();
          _tcpClient?.Close();
        }
        catch (Exception ex)
        {
          GD.PrintErr($"Error during disconnect: {ex.Message}");
        }

        if (_socketThread != null && _socketThread.IsAlive)
        {
          if (!_socketThread.Join(1000)) // Wait up to 1 second
          {
            GD.PrintErr("Socket thread did not terminate gracefully");
          }
        }

        GD.Print("Disconnected from server");
      }
    }

    public bool IsConnected()
    {
      return _currentStatus == ConnectionStatus.Connected &&
        (_localZone != null || (_tcpClient != null && _tcpClient.Connected));
    }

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

    private void SocketThreadWorker()
    {
      try
      {
        // Connect to server
        _tcpClient = new TcpClient
        {
          // A move click is a few dozen bytes and there is nothing behind it to wait for, so Nagle can only
          // hold it back. The server side sets the same option explicitly in SocketServer.
          NoDelay = true
        };
        GD.Print($"Attempting to connect to {ServerName}:{Port}");

        _tcpClient.Connect(ServerName, Port);
        _networkStream = _tcpClient.GetStream();

        GD.Print("Successfully connected to server");
        SetConnectionStatus(ConnectionStatus.Connected);

        // Buffer for reading data
        byte[] buffer = new byte[4096];
        var frames = new EnvelopeFrameReader(MaxFrameLength);

        // Main communication loop
        while (!_shouldStop && _tcpClient.Connected)
        {
          try
          {
            // Wake up twice a second to check _shouldStop. This waits with Poll rather than a ReceiveTimeout on
            // the read: on Windows a timed-out read can come back as "Overlapped I/O operation is in progress"
            // (997) instead of a timeout, which is not told apart from a dead connection and dropped the client.
            if (!_tcpClient.Client.Poll(500_000, SelectMode.SelectRead))
            {
              continue;
            }

            // Readable (or closed), so this returns at once.
            int bytesRead = _networkStream.Read(buffer, 0, buffer.Length);
            if (bytesRead > 0)
            {
              frames.Feed(buffer.AsSpan(0, bytesRead), EnqueueFrame);
            }
            else
            {
              // bytesRead == 0 means the connection was closed by the remote host
              GD.Print("Connection closed by remote host");
              break;
            }
          }
          catch (InvalidDataException ex)
          {
            // A length read off the wire must never size an allocation unchecked; see EnvelopeFrameReader.
            GD.PrintErr($"BnetSocket: {ex.Message} The stream is desynchronised; disconnecting.");
            break;
          }
          catch (Exception ex)
          {
            GD.PrintErr($"Error reading data: {ex.Message}");
            break;
          }
        }
      }
      catch (Exception ex)
      {
        GD.PrintErr($"Socket thread error: {ex.Message}");
        SetConnectionStatus(ConnectionStatus.Disconnected);
      }
      finally
      {
        SetConnectionStatus(ConnectionStatus.Disconnected);
        try
        {
          _networkStream?.Close();
          _tcpClient?.Close();
        }
        catch (Exception ex)
        {
          GD.PrintErr($"Error cleaning up socket: {ex.Message}");
        }
        GD.Print("Socket thread terminated");
      }
    }

    private void EnqueueFrame(ReadOnlySpan<byte> body)
    {
      try
      {
        // Decode the protobuf message
        Envelope envelope = Envelope.Parser.ParseFrom(body);
        NetLog.CountRx(envelope.MessageCase, body.Length);
        // Taken here on the socket thread: the close right behind this frame can reach the main thread first.
        if (envelope.Disconnected != null)
        {
          LastDisconnectReason = envelope.Disconnected.Reason;
        }
        _messageQueue.Enqueue(envelope);
        NetLog.NoteQueueDepth(_messageQueue.Count);
      }
      catch (Exception ex)
      {
        GD.PrintErr($"Failed to parse protobuf message: {ex.Message}");
      }
    }

    private void SendEnvelope(Envelope envelope)
    {
      if (_localZone != null)
      {
        NetLog.TraceTx(envelope);
        _localZone.Receive(envelope);
        return;
      }

      if (_currentStatus == ConnectionStatus.Connected && _networkStream != null)
      {
        try
        {
          // Serialize the protobuf message to a byte array
          using (var memoryStream = new MemoryStream())
          {
            using (var codedOutput = new CodedOutputStream(memoryStream))
            {
              envelope.WriteTo(codedOutput);
            }
            byte[] messageBytes = memoryStream.ToArray();

            // Create a buffer with big-endian length prefix (4 bytes) + message
            byte[] buffer = new byte[4 + messageBytes.Length];

            // Write the length prefix in big-endian format
            buffer[0] = (byte)((messageBytes.Length >> 24) & 0xFF);
            buffer[1] = (byte)((messageBytes.Length >> 16) & 0xFF);
            buffer[2] = (byte)((messageBytes.Length >> 8) & 0xFF);
            buffer[3] = (byte)(messageBytes.Length & 0xFF);

            // Copy the message bytes
            Array.Copy(messageBytes, 0, buffer, 4, messageBytes.Length);

            // Send the complete buffer
            _networkStream.Write(buffer, 0, buffer.Length);
            _networkStream.Flush();

            NetLog.CountTx(envelope.MessageCase, messageBytes.Length);
            NetLog.TraceTx(envelope);
          }
        }
        catch (Exception ex)
        {
          GD.PrintErr($"Failed to send envelope: {ex.Message}");
        }
      }
      else
      {
        GD.PrintErr("Cannot send envelope: not connected to server");
      }
    }

    public override void _ExitTree()
    {
      DisconnectFromServer();
    }
  }
}
