using System;

namespace BestiaBehemothClient.Auth
{
  /// <summary>Which address the game opens in the system browser to sign in.</summary>
  public static class SignInPage
  {
    /// <summary>
    /// Reads the link the login server at <paramref name="loginServerUrl"/> named. Null unless the page is on that
    /// server itself, over https; plain http only where both are this machine, as in development.
    /// </summary>
    public static Uri Of(string loginServerUrl, string link)
    {
      if (!Uri.TryCreate(loginServerUrl, UriKind.Absolute, out var server) ||
          !Uri.TryCreate(link, UriKind.Absolute, out var page))
      {
        return null;
      }

      // Development servers are named localhost in one place and 127.0.0.1 in the other.
      var bothLocal = server.IsLoopback && page.IsLoopback;
      var sameHost = bothLocal || string.Equals(server.IdnHost, page.IdnHost, StringComparison.OrdinalIgnoreCase);
      var isAllowed = page.Scheme == Uri.UriSchemeHttps ? sameHost : page.Scheme == Uri.UriSchemeHttp && bothLocal;

      return isAllowed ? page : null;
    }
  }
}
