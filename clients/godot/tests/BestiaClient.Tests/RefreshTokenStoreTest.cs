using BestiaBehemothClient.Auth;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  /// <summary>A stored token must never be read for another server: whoever receives it can sign in with it.</summary>
  public class RefreshTokenStoreTest
  {
    [Theory]
    [InlineData("https://play.example")]
    [InlineData("https://login.bestia-game.net.example")]
    [InlineData("http://login.bestia-game.net")]
    [InlineData("https://login.bestia-game.net:8443")]
    [InlineData("https://login.bestia-game.net/other")]
    [InlineData("not an address")]
    [InlineData("")]
    public void AnotherServerHasAnotherFile(string other)
    {
      Assert.NotEqual(RefreshTokenStore.PathOf("https://login.bestia-game.net"), RefreshTokenStore.PathOf(other));
    }

    [Theory]
    [InlineData("https://login.bestia-game.net/")]
    [InlineData("https://LOGIN.bestia-game.net")]
    [InlineData("https://login.bestia-game.net:443")]
    [InlineData(" https://login.bestia-game.net ")]
    public void TheSameServerWrittenDifferentlyKeepsItsFile(string same)
    {
      Assert.Equal(RefreshTokenStore.PathOf("https://login.bestia-game.net"), RefreshTokenStore.PathOf(same));
    }
  }
}
