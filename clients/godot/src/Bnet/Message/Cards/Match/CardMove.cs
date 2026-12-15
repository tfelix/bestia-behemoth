using Godot;
using View = Protocol.CardMatchViewSMSG.Types;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>One move of either master, for the board's log.</summary>
  [GlobalClass]
  public partial class CardMove : GodotObject
  {
    [Export] public int Seat { get; set; }

    /// <summary>The move's name, such as "invoke" or "attack".</summary>
    [Export] public string Kind { get; set; } = "";

    /// <summary>The card the move showed; 0 if it showed none.</summary>
    [Export] public int CardRulesId { get; set; }

    [Export] public CardTargetRef Target { get; set; } = new();

    public static CardMove FromProto(View.Move proto)
    {
      var action = proto.Action;
      var move = new CardMove { Seat = CardSeats.Of(proto.Seat), Kind = EnumName.Of(action.ActionCase) };
      switch (action.ActionCase)
      {
        case global::Protocol.CardAction.ActionOneofCase.PlayWellspring:
          move.CardRulesId = (int)action.PlayWellspring.CardRulesId;
          break;
        case global::Protocol.CardAction.ActionOneofCase.Invoke:
          move.CardRulesId = (int)action.Invoke.CardRulesId;
          move.Target = CardTargetRef.FromProto(action.Invoke.Target);
          break;
        case global::Protocol.CardAction.ActionOneofCase.Activate:
          move.Target = CardTargetRef.FromProto(action.Activate.Target);
          break;
        case global::Protocol.CardAction.ActionOneofCase.Discard:
          move.CardRulesId = (int)action.Discard.CardRulesId;
          break;
        case global::Protocol.CardAction.ActionOneofCase.Mill:
          move.CardRulesId = (int)action.Mill.CardRulesId;
          break;
      }

      return move;
    }
  }
}
