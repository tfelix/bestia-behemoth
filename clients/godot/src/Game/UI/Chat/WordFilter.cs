using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Text;

namespace BestiaBehemothClient.Game.UI.Chat
{
  /// <summary>
  /// Masks bad words in what other players wrote. A port of the server's <c>net.bestia.text.WordFilter</c> over the
  /// same lists, embedded from <c>libs/shared</c>; <c>wordfilter-vectors.json</c> holds the two to the same answers.
  /// </summary>
  public sealed class WordFilter
  {
    private static readonly Dictionary<char, string> SpelledOut = new()
    {
      ['ä'] = "ae", ['ö'] = "oe", ['ü'] = "ue", ['ß'] = "ss",
    };

    private static readonly Dictionary<char, char> Leet = new()
    {
      ['0'] = 'o', ['1'] = 'i', ['3'] = 'e', ['4'] = 'a', ['5'] = 's', ['7'] = 't', ['@'] = 'a', ['$'] = 's',
    };

    private static WordFilter _standard;

    private readonly List<Run[]> _contains;
    private readonly List<Run[]> _words;
    private readonly List<Run[]> _allow;
    private readonly List<Run[]> _reserved;

    public WordFilter(string contains, string words, string allow, string reserved)
    {
      _contains = EntriesOf(contains);
      _words = EntriesOf(words);
      _allow = EntriesOf(allow);
      _reserved = EntriesOf(reserved);
    }

    /// <summary>The lists as shipped, read from this assembly.</summary>
    public static WordFilter Standard => _standard ??= new WordFilter(
      Resource("contains.txt"), Resource("words.txt"), Resource("allow.txt"), Resource("reserved.txt")
    );

    /// <summary>False when a word of the name, or all of it read without its spaces ("F u c k"), is bad or reserved.</summary>
    public bool AllowsName(string name)
    {
      var tokens = TokensOf(name);
      if (tokens.Any(token => token.IsWord && IsBad(token.Runs, forName: true)))
      {
        return false;
      }

      return !IsBad(RunsOf(tokens.SelectMany(token => token.Letters)), forName: true);
    }

    /// <summary>The text with every bad word replaced by as many <c>*</c>, so the line keeps its length.</summary>
    public string Mask(string text)
    {
      var chars = text.ToCharArray();
      foreach (var token in TokensOf(text))
      {
        if (!token.IsWord || !IsBad(token.Runs, forName: false))
        {
          continue;
        }

        for (var i = token.Letters[0].At; i <= token.Letters[^1].At; i++)
        {
          chars[i] = '*';
        }
      }

      return new string(chars);
    }

    private bool IsBad(Run[] runs, bool forName)
    {
      if (_words.Any(entry => IsWhole(runs, entry)) || (forName && _reserved.Any(entry => IsWhole(runs, entry))))
      {
        return true;
      }

      return _contains.Any(entry => OccurrencesOf(runs, entry).Any(at => !IsAllowedAt(runs, at, entry.Length)));
    }

    private bool IsAllowedAt(Run[] runs, int at, int length)
    {
      return _allow.Any(entry =>
        OccurrencesOf(runs, entry).Any(start => start <= at && start + entry.Length >= at + length)
      );
    }

    private static string Resource(string name)
    {
      using var stream = typeof(WordFilter).Assembly.GetManifestResourceStream("wordfilter." + name)
        ?? throw new FileNotFoundException("wordfilter/" + name + " is not embedded in the client");
      using var reader = new StreamReader(stream, Encoding.UTF8);
      return reader.ReadToEnd();
    }

    private static List<Run[]> EntriesOf(string list)
    {
      return list.Split('\n')
        .Select(line => line.Trim())
        .Where(line => line.Length > 0 && !line.StartsWith('#'))
        .Select(line => RunsOf(TokensOf(line).SelectMany(token => token.Letters)))
        .Where(runs => runs.Length > 0)
        .ToList();
    }

    private static List<Token> TokensOf(string text)
    {
      var tokens = new List<Token>();
      var current = new List<Letter>();
      for (var at = 0; at < text.Length; at++)
      {
        var folded = Fold(text[at], at);
        if (folded != null)
        {
          current.AddRange(folded);
        }
        else if (current.Count > 0)
        {
          tokens.Add(new Token(current));
          current = new List<Letter>();
        }
      }

      if (current.Count > 0)
      {
        tokens.Add(new Token(current));
      }

      return tokens;
    }

    /// <summary>The letters a char reads as, none for a combining accent, or null when it separates two words.</summary>
    private static List<Letter> Fold(char c, int at)
    {
      // A lone half of an emoji cannot be normalized, and an emoji is no letter anyway.
      if (char.IsSurrogate(c))
      {
        return null;
      }

      var lower = char.ToLowerInvariant(c);
      var spelled = SpelledOut.TryGetValue(lower, out var spelledOut)
        ? spelledOut
        : new string(lower.ToString().Normalize(NormalizationForm.FormD)
          .Where(d => CharUnicodeInfo.GetUnicodeCategory(d) != UnicodeCategory.NonSpacingMark)
          .ToArray());

      var letters = new List<Letter>();
      foreach (var s in spelled)
      {
        var read = Leet.TryGetValue(s, out var leet) ? leet : s;
        if (!char.IsLetter(read))
        {
          return null;
        }

        letters.Add(new Letter(read, at, char.IsLetter(s)));
      }

      return letters;
    }

    private static Run[] RunsOf(IEnumerable<Letter> letters)
    {
      var runs = new List<Run>();
      foreach (var letter in letters)
      {
        if (runs.Count > 0 && runs[^1].Char == letter.Char)
        {
          runs[^1] = new Run(letter.Char, runs[^1].Count + 1);
        }
        else
        {
          runs.Add(new Run(letter.Char, 1));
        }
      }

      return runs.ToArray();
    }

    private static bool IsWhole(Run[] runs, Run[] entry)
    {
      return runs.Length == entry.Length && FitsAt(runs, 0, entry);
    }

    private static IEnumerable<int> OccurrencesOf(Run[] runs, Run[] entry)
    {
      return Enumerable.Range(0, System.Math.Max(0, runs.Length - entry.Length + 1)).Where(at => FitsAt(runs, at, entry));
    }

    private static bool FitsAt(Run[] runs, int at, Run[] entry)
    {
      for (var i = 0; i < entry.Length; i++)
      {
        if (runs[at + i].Char != entry[i].Char || runs[at + i].Count < entry[i].Count)
        {
          return false;
        }
      }

      return true;
    }

    /// <summary>A letter of the folded text and the index of the char it came from; Real is false for a leetspeak digit.</summary>
    private readonly record struct Letter(char Char, int At, bool Real);

    /// <summary>A letter and how often it follows itself: in a text the count it has, in an entry the least it needs.</summary>
    private readonly record struct Run(char Char, int Count);

    private sealed class Token
    {
      public Token(List<Letter> letters)
      {
        Letters = letters;
        Runs = RunsOf(letters);
        IsWord = letters.Any(letter => letter.Real);
      }

      public List<Letter> Letters { get; }

      public Run[] Runs { get; }

      /// <summary>"455" is a number, not a leetspeak "ass".</summary>
      public bool IsWord { get; }
    }
  }
}
