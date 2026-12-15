using Godot;
using View = Protocol.CardMatchViewSMSG.Types;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  [GlobalClass]
  public partial class CardFieldCard : GodotObject
  {
    [Export] public int Id { get; set; }
    [Export] public int CardRulesId { get; set; }
    [Export] public int Seat { get; set; }
    [Export] public bool Exhausted { get; set; }

    /// <summary>Came this turn: may not attack yet.</summary>
    [Export] public bool Drowsy { get; set; }

    /// <summary>Attack and health left; zero for a card that is not a Bestia.</summary>
    [Export] public int Attack { get; set; }

    [Export] public int Health { get; set; }
    [Export] public bool Venomed { get; set; }
    [Export] public int Regrows { get; set; }

    public static CardFieldCard FromProto(View.FieldCard proto)
    {
      return new CardFieldCard
      {
        Id = (int)proto.Id,
        CardRulesId = (int)proto.CardRulesId,
        Seat = CardSeats.Of(proto.Master),
        Exhausted = proto.Exhausted,
        Drowsy = proto.Drowsy,
        Attack = proto.Attack,
        Health = proto.Health,
        Venomed = proto.Venomed,
        Regrows = (int)proto.Regrows,
      };
    }
  }
}
