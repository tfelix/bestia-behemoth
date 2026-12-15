using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text.Json;
using BestiaBehemothClient.Game.UI.Chat;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  /// <summary>The same cases the server's WordFilterTest runs, so the client masks what the server would refuse.</summary>
  public class WordFilterTest
  {
    private static readonly JsonElement Vectors = JsonDocument.Parse(
      File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "wordfilter-vectors.json"))
    ).RootElement;

    public static IEnumerable<object[]> AllowedNames => Strings(Vectors.GetProperty("names").GetProperty("allowed"));

    public static IEnumerable<object[]> RefusedNames => Strings(Vectors.GetProperty("names").GetProperty("refused"));

    public static IEnumerable<object[]> ChatCases => Vectors.GetProperty("chat").EnumerateArray()
      .Select(c => new object[] { c.GetProperty("text").GetString(), c.GetProperty("shown").GetString() });

    [Theory]
    [MemberData(nameof(AllowedNames))]
    public void ANameIsAllowed(string name)
    {
      Assert.True(WordFilter.Standard.AllowsName(name));
    }

    [Theory]
    [MemberData(nameof(RefusedNames))]
    public void ANameIsRefused(string name)
    {
      Assert.False(WordFilter.Standard.AllowsName(name));
    }

    [Theory]
    [MemberData(nameof(ChatCases))]
    public void AChatLineIsMasked(string text, string shown)
    {
      Assert.Equal(shown, WordFilter.Standard.Mask(text));
    }

    private static IEnumerable<object[]> Strings(JsonElement array)
    {
      return array.EnumerateArray().Select(e => new object[] { e.GetString() });
    }
  }
}
