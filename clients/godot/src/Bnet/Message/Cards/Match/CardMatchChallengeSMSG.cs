using Godot;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>Another master challenges this one to a card match. It stands for 30 seconds.</summary>
  [GlobalClass]
  public partial class CardMatchChallengeSMSG : ISMSG
  {
    [Export] public long MatchId { get; set; }
    [Export] public long ChallengerEntityId { get; set; }
    [Export] public string ChallengerName { get; set; } = "";
    [Export] public int ChallengerRating { get; set; }

    public static CardMatchChallengeSMSG FromProto(global::Protocol.CardMatchChallengeSMSG proto)
    {
      return new CardMatchChallengeSMSG
      {
        MatchId = (long)proto.MatchId,
        ChallengerEntityId = (long)proto.ChallengerEntityId,
        ChallengerName = proto.ChallengerName,
        ChallengerRating = (int)proto.ChallengerRating,
      };
    }
  }
}
