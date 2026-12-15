using Godot;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  [GlobalClass]
  public partial class CardUpkeepOption : GodotObject
  {
    [Export] public int Source { get; set; }
    [Export] public int CardRulesId { get; set; }
    [Export] public string Cost { get; set; } = "";
    [Export] public bool CanPay { get; set; }
  }
}
