using Godot;
using System;
using System.IO;
using System.Net.Sockets;
using System.Threading;
using Protocol;
using Google.Protobuf;

namespace BestiaBehemothClient.Bnet.Message
{
  /// <summary>Length-prefixed envelopes over TCP to a zone server, read on a background thread.</summary>
  public sealed class TcpZoneTransport : IZoneTransport
  {
    /// <summary>
    /// Largest inbound frame accepted, matching <c>SocketServer.MAX_FRAME_LENGTH</c> on the server.
    /// </summary>
    /// <remarks>
    /// The two must stay in step. The server refuses anything larger inbound and never frames anything larger
    /// outbound, so a frame over this size cannot be legitimate.
    /// </remarks>
    private const int MaxFrameLength = 1048576;

    private readonly string _serverName;
    private readonly int _port;

    private TcpClient _tcpClient;
    private NetworkStream _networkStream;
    private Thread _socketThread;
    private volatile bool _shouldStop;
    private Action<Envelope> _received;
    private Action<ConnectionStatus> _statusChanged;

    public TcpZoneTransport(string serverName, int port)
    {
      _serverName = serverName;
      _port = port;
    }

    public bool IsConnected => _tcpClient != null && _tcpClient.Connected;

    public void Open(Action<Envelope> received, Action<ConnectionStatus> statusChanged)
    {
      _received = received;
      _statusChanged = statusChanged;
      _statusChanged(ConnectionStatus.Connecting);

      _socketThread = new Thread(SocketThreadWorker)
      {
        IsBackground = true,
        Name = "BnetSocket"
      };
      _socketThread.Start();
    }

    public void Tick(double deltaSeconds)
    {
    }

    public void Close()
    {
      _shouldStop = true;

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
        GD.Print($"Attempting to connect to {_serverName}:{_port}");

        _tcpClient.Connect(_serverName, _port);
        _networkStream = _tcpClient.GetStream();

        GD.Print("Successfully connected to server");
        _statusChanged(ConnectionStatus.Connected);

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
      }
      finally
      {
        _statusChanged(ConnectionStatus.Disconnected);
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
        _received(envelope);
      }
      catch (Exception ex)
      {
        GD.PrintErr($"Failed to parse protobuf message: {ex.Message}");
      }
    }

    public void Send(Envelope envelope)
    {
      if (_networkStream == null)
      {
        GD.PrintErr("Cannot send envelope: not connected to server");
        return;
      }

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
  }
}
