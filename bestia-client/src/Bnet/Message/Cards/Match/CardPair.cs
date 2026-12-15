using Godot;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>A guard blocks an attacker; a pack is two Bestias that attack as one, front and behind.</summary>
  [GlobalClass]
  public partial class CardPair : GodotObject
  {
    /// <summary>The guard, or the Bestia in front.</summary>
    [Export] public int First { get; set; }

    /// <summary>The attacker, or the Bestia behind.</summary>
    [Export] public int Second { get; set; }

    public static CardPair Of(uint first, uint second)
    {
      return new CardPair { First = (int)first, Second = (int)second };
    }
  }
}
