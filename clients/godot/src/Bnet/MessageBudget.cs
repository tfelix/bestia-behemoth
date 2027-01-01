using System;

namespace BestiaBehemothClient.Bnet.Message
{
  /// <summary>
  /// How long one frame hands out received messages before it leaves the rest to the next one, so that a burst, such
  /// as the first sight of a town, is spread over frames.
  /// </summary>
  public static class MessageBudget
  {
    private const double LeastMillis = 6;

    /// <summary>Slow machines have few frames, which must still keep up with what arrives.</summary>
    private const double ShareOfDrawing = 1.0 / 3.0;

    /// <summary>
    /// A message that has waited n times this long gets n times the budget: the queue never stays long, and no frame
    /// has to empty it at once.
    /// </summary>
    private const double PatienceMillis = 100;

    /// <param name="drawingMillis">
    /// How long the last frame took without its messages. With them, each long frame would allow an even longer one.
    /// </param>
    /// <param name="ageMillis">How long ago the next message arrived.</param>
    public static double Millis(double drawingMillis, double ageMillis)
    {
      return Math.Max(LeastMillis, drawingMillis * ShareOfDrawing) * Math.Max(1, ageMillis / PatienceMillis);
    }
  }
}
