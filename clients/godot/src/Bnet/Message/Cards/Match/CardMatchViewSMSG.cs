using System.Linq;
using Godot;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>
  /// What this master may see of a card match, sent after every move. Seats are indexes: 0 sits first, 1 second.
  /// </summary>
  [GlobalClass]
  public partial class CardMatchViewSMSG : ISMSG
  {
    [Export] public long MatchId { get; set; }

    /// <summary>The seat of this master.</summary>
    [Export] public int Seat { get; set; }

    [Export] public int Turn { get; set; }
    [Export] public int ActiveSeat { get; set; }

    /// <summary>"dawn", "first_main", "attack", "guard", "second_main" or "dusk".</summary>
    [Export] public string Phase { get; set; } = "";

    /// <summary>What the match waits for: "mulligan", "initiative", "attackers", "guards", "discard", "upkeep",
    /// "mill" or "arrange".</summary>
    [Export] public string AwaitingKind { get; set; } = "";

    [Export] public int AwaitingSeat { get; set; }

    /// <summary>Indexed by seat.</summary>
    [Export] public Godot.Collections.Array<CardMatchMaster> Masters { get; set; } = [];

    [Export] public Godot.Collections.Array<CardFieldCard> Field { get; set; } = [];

    /// <summary>Oldest first: the last spell resolves first.</summary>
    [Export] public Godot.Collections.Array<CardChainSpell> Chain { get; set; } = [];

    [Export] public Godot.Collections.Array<int> Attackers { get; set; } = [];

    /// <summary>Guard, attacker.</summary>
    [Export] public Godot.Collections.Array<CardPair> Guards { get; set; } = [];

    [Export] public Godot.Collections.Array<CardHandCard> Hand { get; set; } = [];

    /// <summary>Rules ids of the own top cards while this master may order them, the top first.</summary>
    [Export] public Godot.Collections.Array<int> Arrange { get; set; } = [];

    [Export] public CardMatchOptions Options { get; set; } = new();

    /// <summary>The moves of both masters since the last view, oldest first.</summary>
    [Export] public Godot.Collections.Array<CardMove> Moves { get; set; } = [];

    /// <summary>Time left in milliseconds, indexed by seat, as of when the view arrived.</summary>
    [Export] public Godot.Collections.Array<long> ClockMs { get; set; } = [];

    /// <summary>The seat whose time runs; -1 when none does.</summary>
    [Export] public int ClockRunning { get; set; }

    /// <summary>Why the last move of this master was not taken; empty if it was.</summary>
    [Export] public string Refusal { get; set; } = "";

    public static CardMatchViewSMSG FromProto(global::Protocol.CardMatchViewSMSG proto)
    {
      return new CardMatchViewSMSG
      {
        MatchId = (long)proto.MatchId,
        Seat = CardSeats.Of(proto.Seat),
        Turn = (int)proto.Turn,
        ActiveSeat = CardSeats.Of(proto.Active),
        Phase = EnumName.Of(proto.Phase),
        AwaitingKind = EnumName.Of(proto.Awaiting.Kind),
        AwaitingSeat = CardSeats.Of(proto.Awaiting.Seat),
        Masters = [CardMatchMaster.FromProto(proto.First), CardMatchMaster.FromProto(proto.Second)],
        Field = new(proto.Field.Select(CardFieldCard.FromProto)),
        Chain = new(proto.Chain.Select(CardChainSpell.FromProto)),
        Attackers = new(proto.Battle.Attackers.Select(id => (int)id)),
        Guards = new(proto.Battle.Guards.Select(g => CardPair.Of(g.Guard, g.Attacker))),
        Hand = new(proto.Hand.Select(h => new CardHandCard { Position = (int)h.Position, CardRulesId = (int)h.CardRulesId })),
        Arrange = new(proto.Arrange.Select(id => (int)id)),
        Options = CardMatchOptions.FromProto(proto.Options),
        Moves = new(proto.Moves.Select(CardMove.FromProto)),
        ClockMs = [(long)proto.Clock.FirstMs, (long)proto.Clock.SecondMs],
        ClockRunning = CardSeats.Of(proto.Clock.Running),
        Refusal = proto.Refusal,
      };
    }
  }
}
