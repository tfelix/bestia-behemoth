using System.Linq;
using Godot;
using View = Protocol.CardMatchViewSMSG.Types;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>What the master may do now, as the rules found it.</summary>
  [GlobalClass]
  public partial class CardMatchOptions : GodotObject
  {
    /// <summary>Hand positions.</summary>
    [Export] public Godot.Collections.Array<int> Wellsprings { get; set; } = [];

    /// <summary>Field ids of Wellsprings that may give mana.</summary>
    [Export] public Godot.Collections.Array<int> Channels { get; set; } = [];

    [Export] public Godot.Collections.Array<CardInvokeOption> Invokes { get; set; } = [];
    [Export] public Godot.Collections.Array<CardActivateOption> Activations { get; set; } = [];
    [Export] public Godot.Collections.Array<int> Attackers { get; set; } = [];

    /// <summary>Guard, attacker.</summary>
    [Export] public Godot.Collections.Array<CardPair> Guards { get; set; } = [];

    /// <summary>Attackers that need more than one guard, with the number.</summary>
    [Export] public Godot.Collections.Dictionary<int, int> GuardsNeeded { get; set; } = [];

    /// <summary>Front, behind.</summary>
    [Export] public Godot.Collections.Array<CardPair> Packs { get; set; } = [];

    /// <summary>Null unless a card asks for its upkeep now.</summary>
    [Export] public CardUpkeepOption Upkeep { get; set; }

    [Export] public bool Mulligan { get; set; }
    [Export] public bool OnlyPass { get; set; }

    public static CardMatchOptions FromProto(View.Options proto)
    {
      var options = new CardMatchOptions
      {
        Wellsprings = new(proto.Wellsprings.Select(p => (int)p)),
        Channels = new(proto.Channels.Select(id => (int)id)),
        Attackers = new(proto.Attackers.Select(id => (int)id)),
        Guards = new(proto.Guards.Select(g => CardPair.Of(g.Guard, g.Attacker))),
        Packs = new(proto.Packs.Select(p => CardPair.Of(p.Front, p.Behind))),
        Mulligan = proto.Mulligan,
        OnlyPass = proto.OnlyPass,
      };
      foreach (var invoke in proto.Invokes)
      {
        options.Invokes.Add(new CardInvokeOption
        {
          Position = (int)invoke.Position,
          CardRulesId = (int)invoke.CardRulesId,
          Targets = new(invoke.Targets.Select(CardTargetRef.FromProto)),
          MaxX = (int)invoke.MaxX,
        });
      }

      foreach (var activate in proto.Activations)
      {
        options.Activations.Add(new CardActivateOption
        {
          Source = (int)activate.Source,
          Ability = (int)activate.Ability,
          CardRulesId = (int)activate.CardRulesId,
          Text = activate.Text,
          Targets = new(activate.Targets.Select(CardTargetRef.FromProto)),
        });
      }

      foreach (var (attacker, needed) in proto.GuardsNeeded)
      {
        options.GuardsNeeded[(int)attacker] = (int)needed;
      }

      if (proto.Upkeep != null)
      {
        options.Upkeep = new CardUpkeepOption
        {
          Source = (int)proto.Upkeep.Source,
          CardRulesId = (int)proto.Upkeep.CardRulesId,
          Cost = proto.Upkeep.Cost,
          CanPay = proto.Upkeep.CanPay,
        };
      }

      return options;
    }
  }
}
