using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Cards
{
  /// <summary>GDScript names a seat by its index: 0 for the first, 1 for the second, -1 for none.</summary>
  public static class CardSeats
  {
    public static int Of(CardSeat seat)
    {
      return seat switch
      {
        CardSeat.First => 0,
        CardSeat.Second => 1,
        _ => -1,
      };
    }

    public static CardSeat ToProto(int seat)
    {
      return seat == 1 ? CardSeat.Second : CardSeat.First;
    }
  }
}
