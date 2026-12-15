using Godot;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  [GlobalClass]
  public partial class CardActivateOption : GodotObject
  {
    [Export] public int Source { get; set; }
    [Export] public int Ability { get; set; }
    [Export] public int CardRulesId { get; set; }
    [Export] public string Text { get; set; } = "";
    [Export] public Godot.Collections.Array<CardTargetRef> Targets { get; set; } = [];
  }
}
