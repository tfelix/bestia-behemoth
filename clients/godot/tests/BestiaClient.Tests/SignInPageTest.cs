using BestiaBehemothClient.Auth;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  public class SignInPageTest
  {
    [Theory]
    [InlineData("https://login.example", "https://login.example/game-login?session=a%2Fb&x=1")]
    [InlineData("https://Login.Example/", "https://login.example/game-login")]
    [InlineData("https://login.example:8443", "https://login.example/game-login")]
    [InlineData("http://localhost:8080", "http://localhost:8080/game-login")]
    [InlineData("http://127.0.0.1:8080", "http://localhost:8080/game-login")]
    [InlineData("http://[::1]:8080", "http://127.0.0.1:8080/game-login")]
    public void A_page_of_the_login_server_is_opened(string server, string link)
    {
      var page = SignInPage.Of(server, link);

      Assert.NotNull(page);
      Assert.Equal(link, page.AbsoluteUri);
    }

    [Theory]
    [InlineData("https://login.example", "https://other.example/game-login")]
    [InlineData("https://login.example", "https://login.example.other.example/game-login")]
    [InlineData("https://login.example", "https://login.example@other.example/game-login")]
    [InlineData("https://login.example", "http://login.example/game-login")]
    [InlineData("http://login.example", "http://login.example/game-login")]
    [InlineData("https://login.example", "http://localhost:8080/game-login")]
    [InlineData("https://login.example", "file:///C:/Windows/notepad.exe")]
    [InlineData("http://localhost:8080", "file:///C:/Windows/notepad.exe")]
    [InlineData("https://login.example", "steam://run/1")]
    [InlineData("https://login.example", "/game-login")]
    [InlineData("https://login.example", "notepad.exe")]
    [InlineData("https://login.example", "")]
    [InlineData("https://login.example", null)]
    [InlineData("", "https://login.example/game-login")]
    public void Anything_else_is_not(string server, string link)
    {
      Assert.Null(SignInPage.Of(server, link));
    }
  }
}
