using Godot;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>A card match is over, with this master's rating and record after it.</summary>
  [GlobalClass]
  public partial class CardMatchEndSMSG : ISMSG
  {
    [Export] public long MatchId { get; set; }

    /// <summary>"won", "lost", "draw" or "aborted".</summary>
    [Export] public string Result { get; set; } = "";

    /// <summary>"played_out", "conceded", "timeout", "disconnected", "walked_away", "attacked" or "cards_not_owned".</summary>
    [Export] public string Reason { get; set; } = "";

    [Export] public int RatingBefore { get; set; }
    [Export] public int RatingAfter { get; set; }
    [Export] public int Wins { get; set; }
    [Export] public int Losses { get; set; }
    [Export] public int Draws { get; set; }

    public static CardMatchEndSMSG FromProto(global::Protocol.CardMatchEndSMSG proto)
    {
      return new CardMatchEndSMSG
      {
        MatchId = (long)proto.MatchId,
        Result = EnumName.Of(proto.Result),
        Reason = EnumName.Of(proto.Reason),
        RatingBefore = (int)proto.RatingBefore,
        RatingAfter = (int)proto.RatingAfter,
        Wins = (int)proto.Wins,
        Losses = (int)proto.Losses,
        Draws = (int)proto.Draws,
      };
    }
  }
}
