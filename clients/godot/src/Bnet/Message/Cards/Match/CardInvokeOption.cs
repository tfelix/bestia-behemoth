using Godot;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  [GlobalClass]
  public partial class CardInvokeOption : GodotObject
  {
    [Export] public int Position { get; set; }
    [Export] public int CardRulesId { get; set; }

    /// <summary>A target of kind "none" stands for an invoke without a target.</summary>
    [Export] public Godot.Collections.Array<CardTargetRef> Targets { get; set; } = [];

    /// <summary>For a card with X in its cost: the largest X the master can pay.</summary>
    [Export] public int MaxX { get; set; }
  }
}
