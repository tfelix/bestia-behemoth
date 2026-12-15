using Godot;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  [GlobalClass]
  public partial class CardHandCard : GodotObject
  {
    /// <summary>The draw number the master names the card by.</summary>
    [Export] public int Position { get; set; }

    [Export] public int CardRulesId { get; set; }
  }
}
