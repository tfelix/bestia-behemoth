using Godot;

namespace BestiaBehemothClient.Bnet.Message.Quest
{
  /// <summary>A blackboard's window: every open quest as the played master sees it. Every board shows the same list.</summary>
  [GlobalClass]
  public partial class BlackboardSMSG : ISMSG
  {
    [Export] public ulong BoardEntityId { get; set; }
    [Export] public string PlaceName { get; set; } = "";
    [Export] public Godot.Collections.Array<QuestEntry> Quests { get; set; } = [];
    [Export] public Godot.Collections.Array<BlackboardRunEntry> Runs { get; set; } = [];
    [Export] public int OpenPostings { get; set; }
    [Export] public int MaxPostings { get; set; }
    [Export] public int MaxAmount { get; set; }
    [Export] public long MaxCoinsEach { get; set; }
    [Export] public Godot.Collections.Array<BlackboardNoticeEntry> Notices { get; set; } = [];

    /// <summary>The towns a Transport may go to, by settlement.</summary>
    [Export] public Godot.Collections.Dictionary<int, string> Destinations { get; set; } = [];

    /// <summary>The settlement the board stands in, 0 out in the wilds.</summary>
    [Export] public int Settlement { get; set; }

    /// <summary>The world bosses the viewer has seen, by lair feature id to species id: what a bounty may name.</summary>
    [Export] public Godot.Collections.Dictionary<long, long> Lairs { get; set; } = [];

    /// <summary>Set in the answer to a quote: what the Transport or Bodyguard being written would ask.</summary>
    [Export] public bool HasQuote { get; set; }
    [Export] public int QuoteDestination { get; set; }
    [Export] public double QuoteKm { get; set; }
    [Export] public int QuoteShortestJobMinutes { get; set; }
    [Export] public int QuoteSuggestedJobMinutes { get; set; }
    [Export] public int QuoteDangerLevel { get; set; }
    [Export] public long QuoteCollateral { get; set; }
    [Export] public long QuoteExp { get; set; }

    public static BlackboardSMSG FromProto(global::Protocol.BlackboardSMSG proto)
    {
      var board = new BlackboardSMSG
      {
        BoardEntityId = proto.BoardEntityId,
        PlaceName = proto.PlaceName,
        OpenPostings = (int)proto.OpenPostings,
        MaxPostings = (int)proto.MaxPostings,
        MaxAmount = (int)proto.MaxAmount,
        MaxCoinsEach = proto.MaxCoinsEach,
        Settlement = proto.Settlement,
        HasQuote = proto.Quote != null,
        QuoteDestination = proto.Quote?.Destination ?? 0,
        QuoteKm = proto.Quote?.Km ?? 0,
        QuoteShortestJobMinutes = (int)(proto.Quote?.ShortestJobMinutes ?? 0),
        QuoteSuggestedJobMinutes = (int)(proto.Quote?.SuggestedJobMinutes ?? 0),
        QuoteDangerLevel = (int)(proto.Quote?.DangerLevel ?? 0),
        QuoteCollateral = proto.Quote?.Collateral ?? 0,
        QuoteExp = proto.Quote?.Exp ?? 0
      };
      foreach (var lair in proto.Lairs)
      {
        board.Lairs[lair.FeatureId] = lair.SpeciesId;
      }
      foreach (var destination in proto.Destinations)
      {
        board.Destinations[destination.Settlement] = destination.Name;
      }
      foreach (var run in proto.Runs)
      {
        board.Runs.Add(BlackboardRunEntry.FromProto(run));
      }
      foreach (var quest in proto.Quests)
      {
        board.Quests.Add(QuestEntry.FromProto(quest));
      }
      foreach (var notice in proto.Notices)
      {
        board.Notices.Add(BlackboardNoticeEntry.FromProto(notice));
      }

      return board;
    }
  }
}
