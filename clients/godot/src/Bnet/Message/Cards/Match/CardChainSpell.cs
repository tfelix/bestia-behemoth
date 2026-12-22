using Godot;
using View = Protocol.CardMatchViewSMSG.Types;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>A spell on the chain, or an ability of a card on the field.</summary>
  [GlobalClass]
  public partial class CardChainSpell : GodotObject
  {
    [Export] public int Id { get; set; }
    [Export] public int Seat { get; set; }
    [Export] public int CardRulesId { get; set; }
    [Export] public CardTargetRef Target { get; set; } = new();

    /// <summary>-1 for a spell from the hand.</summary>
    [Export] public int Ability { get; set; } = -1;

    /// <summary>The field id of the card an ability belongs to; 0 for a spell from the hand.</summary>
    [Export] public int Source { get; set; }

    [Export] public int X { get; set; }

    public static CardChainSpell FromProto(View.Spell proto)
    {
      return new CardChainSpell
      {
        Id = (int)proto.Id,
        Seat = CardSeats.Of(proto.Master),
        CardRulesId = (int)proto.CardRulesId,
        Target = CardTargetRef.FromProto(proto.Target),
        Ability = proto.HasAbility ? (int)proto.Ability : -1,
        Source = (int)proto.Source,
        X = (int)proto.X,
      };
    }
  }
}
