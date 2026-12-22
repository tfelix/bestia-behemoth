using Godot;
using System;
using System.Collections.Concurrent;
using System.IO;
using System.Net.Sockets;
using System.Threading;
using Protocol;
using Google.Protobuf;

namespace BestiaBehemothClient.Bnet.Message
{
  /// <summary>
  /// Length-prefixed envelopes over TCP to a zone server, read and written on background threads, so a slow line never
  /// holds up a frame.
  /// </summary>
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

    /// <summary>How long a close waits for what is still to be sent.</summary>
    private const int FlushMillis = 200;

    private readonly string _serverName;
    private readonly int _port;
    private readonly bool _useTls;

    private readonly BlockingCollection<byte[]> _outgoing = new();

    private TcpClient _tcpClient;
    private Stream _stream;
    private Thread _socketThread;
    private Thread _writeThread;
    private volatile bool _shouldStop;
    private Action<Envelope> _received;
    private Action<ConnectionStatus> _statusChanged;

    public TcpZoneTransport(string serverName, int port, bool useTls)
    {
      _serverName = serverName;
      _port = port;
      _useTls = useTls;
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

      // What was sent last, such as a logout, still goes out if the line takes it.
      _outgoing.CompleteAdding();
      _writeThread?.Join(FlushMillis);

      try
      {
        // Ends the blocking read as well.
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

        _stream = ZoneStream.Connect(_tcpClient, _serverName, _port, _useTls);
        _writeThread = new Thread(WriteThreadWorker)
        {
          IsBackground = true,
          Name = "BnetSocketWriter"
        };
        _writeThread.Start();

        GD.Print($"Successfully connected to server, {(_useTls ? "encrypted" : "not encrypted")}");
        _statusChanged(ConnectionStatus.Connected);

        // Buffer for reading data
        byte[] buffer = new byte[4096];
        var frames = new EnvelopeFrameReader(MaxFrameLength);

        // Main communication loop
        while (!_shouldStop && _tcpClient.Connected)
        {
          try
          {
            // Without a timeout: on Windows a timed-out read can come back as "Overlapped I/O operation is in
            // progress" (997), which is not told apart from a dead connection. Close ends it instead.
            int bytesRead = _stream.Read(buffer, 0, buffer.Length);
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
            if (!_shouldStop)
            {
              GD.PrintErr($"Error reading data: {ex.Message}");
            }
            break;
          }
        }
      }
      catch (Exception ex)
      {
        if (!_shouldStop)
        {
          GD.PrintErr($"Socket thread error: {ex.Message}");
        }
      }
      finally
      {
        _statusChanged(ConnectionStatus.Disconnected);
        _outgoing.CompleteAdding();
        try
        {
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

    private void WriteThreadWorker()
    {
      try
      {
        foreach (var frame in _outgoing.GetConsumingEnumerable())
        {
          _stream.Write(frame, 0, frame.Length);
        }
      }
      catch (Exception ex)
      {
        if (!_shouldStop)
        {
          GD.PrintErr($"Failed to send: {ex.Message}");
        }
        // Ends the reading too, which reports the lost connection.
        _tcpClient.Close();
      }
    }

    public void Send(Envelope envelope)
    {
      if (_stream == null || _outgoing.IsAddingCompleted)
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

          _outgoing.Add(buffer);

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
