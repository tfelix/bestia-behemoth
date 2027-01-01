using System;
using BestiaBehemothClient.Bnet.Message;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  public class MessageBudgetTest
  {
    private const double FrameAt60Fps = 1000.0 / 60;

    [Fact]
    public void A_fresh_burst_gets_a_small_part_of_a_frame()
    {
      Assert.Equal(6, MessageBudget.Millis(FrameAt60Fps, ageMillis: 0));
      Assert.Equal(6, MessageBudget.Millis(FrameAt60Fps, ageMillis: 99));
    }

    [Fact]
    public void A_slow_machine_gets_more_per_frame()
    {
      Assert.Equal(50, MessageBudget.Millis(drawingMillis: 150, ageMillis: 0), 3);
    }

    [Theory]
    [InlineData(100, 2)]
    [InlineData(400, 3)]
    public void A_burst_is_spread_over_frames_of_nearly_normal_length(double burstMillis, int mostNormalFrames)
    {
      const double drawingMillis = 10;
      double left = burstMillis, now = 0, lastFrame = FrameAt60Fps, spent = 0, longest = 0;

      while (left > 0)
      {
        spent = Math.Min(left, MessageBudget.Millis(lastFrame - spent, now));
        left -= spent;
        lastFrame = Math.Max(FrameAt60Fps, drawingMillis + spent);
        longest = Math.Max(longest, lastFrame);
        now += lastFrame;
      }

      Assert.InRange(longest, 0, mostNormalFrames * FrameAt60Fps);
    }

    [Theory]
    [InlineData(10, 0.3)]
    [InlineData(100, 0.3)]
    public void The_queue_stays_short_under_a_steady_load(double drawingMillis, double load)
    {
      double waiting = 0, lastFrame = drawingMillis, spent = 0, oldest = 0;

      for (var frame = 0; frame < 2000; frame++)
      {
        // Messages arrive evenly, so the age of the oldest is how long the waiting ones took to arrive.
        waiting += lastFrame * load;
        oldest = waiting / load;
        spent = Math.Min(waiting, MessageBudget.Millis(lastFrame - spent, oldest));
        waiting -= spent;
        lastFrame = drawingMillis + spent;
      }

      Assert.InRange(oldest, 0, 2.5 * lastFrame);
    }
  }
}
