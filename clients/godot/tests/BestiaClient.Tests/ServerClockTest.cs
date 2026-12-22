using System;
using BestiaBehemothClient.Bnet.Message;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  public class ServerClockTest
  {
    private const double Tick = 50;
    private const double Frame = 1000.0 / 60;

    /// <summary>The server's clock runs far ahead of the client's, as Unix time does of the time since start.</summary>
    private const double Zero = 1_797_000_000_000;

    [Fact]
    public void DrawsTheWorldAFixedDelayBehindWhenDeliveryIsSteady()
    {
      var clock = new ServerClock();
      for (var t = 0.0; t < 2000; t += Tick) clock.Observe(Zero + t, t + 30);

      Assert.Equal(ServerClock.MinDelay, clock.Delay);
      Assert.Equal(Zero + 2000 - 30 - ServerClock.MinDelay, clock.PlaybackTime(2000), 3);
    }

    [Fact]
    public void PlaysEvenlyThroughLateMessages()
    {
      var clock = new ServerClock();
      var random = new Random(7);
      var nextTick = 0.0;
      double? last = null;

      for (var now = 0.0; now < 20_000; now += Frame)
      {
        for (; nextTick <= now; nextTick += Tick) clock.Observe(Zero + nextTick, nextTick + 30 + random.NextDouble() * 80);

        var shown = clock.PlaybackTime(now);
        if (last is { } before) Assert.InRange(shown - before, Frame * 0.94, Frame * 1.06);
        last = shown;
      }

      Assert.InRange(clock.Delay, 110, 131);
    }

    [Fact]
    public void AMessageLateByLessThanTheDelayStillComesBeforeItsMomentIsDrawn()
    {
      var clock = new ServerClock();
      for (var t = 0.0; t < 2000; t += Tick) clock.Observe(Zero + t, t + 30);

      Assert.True(clock.PlaybackTime(2000 + 30 + 90) < Zero + 2000);
    }

    [Fact]
    public void JumpsWhenTheServerRestartsItsClock()
    {
      var clock = new ServerClock();
      clock.Observe(Zero, 30);
      clock.PlaybackTime(100);

      clock.Reset();
      clock.Observe(Zero + 60_000, 130);

      Assert.Equal(Zero + 60_000 - ServerClock.MinDelay, clock.PlaybackTime(130), 3);
    }
  }
}
