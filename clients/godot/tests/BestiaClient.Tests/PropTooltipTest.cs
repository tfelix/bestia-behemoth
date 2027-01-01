using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text.RegularExpressions;
using BestiaBehemothClient.Game.World;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  /// <summary>What the tooltip of a prop says, against the server files it is mirrored from.</summary>
  public class PropTooltipTest
  {
    private static readonly PropAppearance.PropAction[] Gathering =
    {
      PropAppearance.PropAction.Collect, PropAppearance.PropAction.Mine, PropAppearance.PropAction.Chop,
      PropAppearance.PropAction.Break
    };

    [Fact]
    public void EveryGatherablePropHasAName()
    {
      foreach (var (name, kind) in Kinds().Where(entry => Gathering.Contains(entry.Kind.Action)))
      {
        Assert.True(kind.YieldItemId > 0 || !string.IsNullOrEmpty(kind.NameKey), $"{name} has no name");
      }
    }

    [Fact]
    public void EveryNameKeyIsTranslated()
    {
      var table = Read("general.csv");

      foreach (var (_, kind) in Kinds().Where(entry => !string.IsNullOrEmpty(entry.Kind.NameKey)))
      {
        Assert.Contains($"\n{kind.NameKey},", table);
      }
    }

    [Fact]
    public void YieldsAreTheServersCollectItems()
    {
      var rows = Regex.Split(Read("prop-kinds.yml"), @"\n  - kind: ").Skip(1).ToDictionary(
        row => Regex.Match(row, @"^\w+").Value,
        row => Regex.Match(row, @"\n    collect: \{ item-id: (\d+)"));

      foreach (var (name, kind) in Kinds())
      {
        var collect = rows[name];
        Assert.True(kind.YieldItemId == (collect.Success ? int.Parse(collect.Groups[1].Value) : 0), name);
      }
    }

    /// <summary>The server's kinds in ordinal order, each with its row here.</summary>
    private static List<(string Name, PropAppearance.Kind Kind)> Kinds()
    {
      var source = Regex.Replace(Read("StaticEntityKind.kt"), @"/\*.*?\*/|//[^\n]*", "", RegexOptions.Singleline);
      var body = Regex.Match(source, @"enum class StaticEntityKind \{(.*?);", RegexOptions.Singleline).Groups[1].Value;
      var names = Regex.Matches(body, @"[A-Z][A-Z_]+").Select(match => match.Value).ToList();
      Assert.Equal("TREE", names[0]);

      return names.Select((name, ordinal) => (name, PropAppearance.Of(ordinal))).ToList();
    }

    private static string Read(string file)
    {
      return File.ReadAllText(Path.Combine(AppContext.BaseDirectory, file)).Replace("\r\n", "\n");
    }
  }
}
