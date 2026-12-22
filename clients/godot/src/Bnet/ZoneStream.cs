using System.IO;
using System.Net.Security;
using System.Net.Sockets;

namespace BestiaBehemothClient.Bnet.Message
{
  /// <summary>The byte stream to a zone's game socket.</summary>
  public static class ZoneStream
  {
    /// <summary>
    /// Connects <paramref name="client"/>. With <paramref name="useTls"/> the stream is encrypted and the server has
    /// to prove by its certificate that it is <paramref name="host"/>; otherwise this throws.
    /// </summary>
    /// <param name="isTrusted">Judges the certificate instead of the system, for tests.</param>
    public static Stream Connect(
      TcpClient client, string host, int port, bool useTls, RemoteCertificateValidationCallback isTrusted = null)
    {
      client.Connect(host, port);
      if (!useTls)
      {
        return client.GetStream();
      }

      var tls = new SslStream(client.GetStream(), leaveInnerStreamOpen: false, isTrusted);
      try
      {
        tls.AuthenticateAsClient(host);
        return tls;
      }
      catch
      {
        tls.Dispose();
        throw;
      }
    }
  }
}
