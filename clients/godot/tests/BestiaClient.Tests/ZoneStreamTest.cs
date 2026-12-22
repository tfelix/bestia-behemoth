using System;
using System.IO;
using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Threading.Tasks;
using BestiaBehemothClient.Bnet.Message;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  public sealed class ZoneStreamTest : IDisposable
  {
    private readonly TcpListener _listener = new(IPAddress.Loopback, 0);
    private readonly TcpClient _client = new();

    public ZoneStreamTest()
    {
      _listener.Start();
    }

    private int Port => ((IPEndPoint)_listener.LocalEndpoint).Port;

    public void Dispose()
    {
      _client.Dispose();
      _listener.Stop();
    }

    [Fact]
    public async Task EncryptsWhatIsSent()
    {
      var server = ServeOneByteBack();

      using var stream = ZoneStream.Connect(_client, "localhost", Port, useTls: true, (_, _, _, _) => true);
      stream.WriteByte(42);

      Assert.True(Assert.IsType<SslStream>(stream).IsEncrypted);
      Assert.Equal(43, stream.ReadByte());
      await server;
    }

    [Fact]
    public async Task RefusesAServerItCannotVerify()
    {
      var server = ServeOneByteBack();

      Assert.Throws<AuthenticationException>(() => ZoneStream.Connect(_client, "localhost", Port, useTls: true));
      await Assert.ThrowsAnyAsync<Exception>(() => server);
    }

    [Fact]
    public void ReadsTheSocketItselfWithoutTls()
    {
      using var stream = ZoneStream.Connect(_client, "localhost", Port, useTls: false);

      Assert.IsType<NetworkStream>(stream);
    }

    private async Task ServeOneByteBack()
    {
      using var accepted = await _listener.AcceptTcpClientAsync();
      using var tls = new SslStream(accepted.GetStream());
      using var certificate = SelfSigned();
      await tls.AuthenticateAsServerAsync(certificate);

      var received = new byte[1];
      await tls.ReadExactlyAsync(received);
      await tls.WriteAsync(new[] { (byte)(received[0] + 1) });
    }

    private static X509Certificate2 SelfSigned()
    {
      using var key = RSA.Create(2048);
      var request = new CertificateRequest("CN=localhost", key, HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1);
      using var certificate = request.CreateSelfSigned(DateTimeOffset.UtcNow.AddDays(-1), DateTimeOffset.UtcNow.AddDays(1));
      // Windows can only serve a key that went through a store format.
      return new X509Certificate2(certificate.Export(X509ContentType.Pfx));
    }
  }
}
