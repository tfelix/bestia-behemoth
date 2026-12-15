using System.Linq;
using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>
  /// One move in a card match. <see cref="Kind"/> names the move; only the fields that move uses are read. A hand card
  /// is named by its position: the server fills in the face.
  /// </summary>
  [Godot.GlobalClass]
  public partial class CardMatchActionCMSG : ICMSG
  {
    public long MatchId { get; set; }

    /// <summary>"keep", "mulligan", "pass", "channel", "play_wellspring", "invoke", "activate", "form_pack", "attack",
    /// "guard", "discard", "arrange", "pay_upkeep", "skip_upkeep" or "concede".</summary>
    public string Kind { get; set; } = "pass";

    public int Position { get; set; }

    /// <summary>The own field card that channels or activates; the front Bestia of a pack.</summary>
    public int Source { get; set; }

    public int Ability { get; set; }

    /// <summary>The Bestia behind in a pack.</summary>
    public int Behind { get; set; }

    public CardTargetRef Target { get; set; }
    public int X { get; set; }

    /// <summary>The attackers, or the arranged cards for the top of the deck.</summary>
    public Godot.Collections.Array<int> Ids { get; set; } = [];

    /// <summary>The arranged cards for the bottom of the deck.</summary>
    public Godot.Collections.Array<int> Bottom { get; set; } = [];

    /// <summary>Guard, attacker.</summary>
    public Godot.Collections.Array<CardPair> Guards { get; set; } = [];

    public override Envelope ToEnvelope()
    {
      return new Envelope { CardMatchAction = new global::Protocol.CardMatchActionCMSG { MatchId = (ulong)MatchId, Action = Action() } };
    }

    private CardAction Action()
    {
      return Kind switch
      {
        "keep" => new CardAction { Keep = new() },
        "mulligan" => new CardAction { Mulligan = new() },
        "channel" => new CardAction { Channel = new() { Source = (uint)Source } },
        "play_wellspring" => new CardAction { PlayWellspring = new() { Position = (uint)Position } },
        "invoke" => new CardAction
        {
          Invoke = new() { Position = (uint)Position, Target = Target?.ToProto(), X = (uint)X },
        },
        "activate" => new CardAction
        {
          Activate = new() { Source = (uint)Source, Ability = (uint)Ability, Target = Target?.ToProto() },
        },
        "form_pack" => new CardAction { FormPack = new() { Front = (uint)Source, Behind = (uint)Behind } },
        "attack" => new CardAction { Attack = new() { Attackers = { Ids.Select(id => (uint)id) } } },
        "guard" => new CardAction
        {
          Guard = new()
          {
            Guards = { Guards.Select(g => new CardGuardOrder { Guard = (uint)g.First, Attacker = (uint)g.Second }) },
          },
        },
        "discard" => new CardAction { Discard = new() { Position = (uint)Position } },
        "arrange" => new CardAction
        {
          Arrange = new() { Top = { Ids.Select(id => (uint)id) }, Bottom = { Bottom.Select(id => (uint)id) } },
        },
        "pay_upkeep" => new CardAction { PayUpkeep = new() },
        "skip_upkeep" => new CardAction { SkipUpkeep = new() },
        "concede" => new CardAction { Concede = new() },
        _ => new CardAction { Pass = new() },
      };
    }
  }
}
