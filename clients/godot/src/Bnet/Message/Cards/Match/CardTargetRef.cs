using Protocol;
using Godot;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>What a card or an ability aims at. The board hands one back unchanged when it acts.</summary>
  [GlobalClass]
  public partial class CardTargetRef : GodotObject
  {
    /// <summary>"none", "master", "bestia", "fixture" or "spell".</summary>
    [Export] public string Kind { get; set; } = "none";

    /// <summary>The field id or the spell id.</summary>
    [Export] public int Id { get; set; }

    /// <summary>For a master: 0 for the first seat, 1 for the second.</summary>
    [Export] public int Seat { get; set; } = -1;

    public static CardTargetRef FromProto(CardTarget proto)
    {
      return proto?.TargetCase switch
      {
        CardTarget.TargetOneofCase.Master => new CardTargetRef { Kind = "master", Seat = CardSeats.Of(proto.Master) },
        CardTarget.TargetOneofCase.Bestia => new CardTargetRef { Kind = "bestia", Id = (int)proto.Bestia },
        CardTarget.TargetOneofCase.Fixture => new CardTargetRef { Kind = "fixture", Id = (int)proto.Fixture },
        CardTarget.TargetOneofCase.Spell => new CardTargetRef { Kind = "spell", Id = (int)proto.Spell },
        _ => new CardTargetRef(),
      };
    }

    public CardTarget ToProto()
    {
      return Kind switch
      {
        "master" => new CardTarget { Master = CardSeats.ToProto(Seat) },
        "bestia" => new CardTarget { Bestia = (uint)Id },
        "fixture" => new CardTarget { Fixture = (uint)Id },
        "spell" => new CardTarget { Spell = (uint)Id },
        _ => new CardTarget(),
      };
    }
  }
}
