using System;

namespace BestiaBehemothClient.Bnet.Message
{
  /// <summary>
  /// Tells which moment of the server's world to draw: a little in the past, so that a message which took longer than
  /// usual still arrives before its moment is drawn.
  /// </summary>
  /// <remarks>All times are milliseconds; the two clocks need not agree on their zero.</remarks>
  public sealed class ServerClock
  {
    public const double MinDelay = 100;
    public const double MaxDelay = 250;

    /// <summary>Room for the frame a message waits in before it is handled.</summary>
    private const double DelayMargin = 50;

    /// <summary>The fastest delivery of the current and the last window counts, so a changed route is learned.</summary>
    private const double WindowLength = 5000;

    /// <summary>How much faster or slower than real time the playback may run to correct itself.</summary>
    private const double MaxSlew = 0.05;

    /// <summary>Off by this much, it jumps instead.</summary>
    private const double JumpAt = 1000;

    private double _windowStart = double.NegativeInfinity;
    private double _fastest = double.PositiveInfinity;
    private double _fastestBefore = double.PositiveInfinity;
    private double _latest;
    private double _latestBefore;

    private double _playback;
    private double _playbackAt;
    private bool _isPlaying;

    public bool IsSynced => !double.IsPositiveInfinity(Fastest);

    private double Fastest => Math.Min(_fastest, _fastestBefore);

    /// <summary>How far behind the newest server time the world is drawn.</summary>
    public double Delay
    {
      get
      {
        var jitter = Math.Max(_latest, _latestBefore) - Fastest;
        return Math.Clamp(jitter + DelayMargin, MinDelay, MaxDelay);
      }
    }

    public void Reset()
    {
      _windowStart = double.NegativeInfinity;
      _fastest = _fastestBefore = double.PositiveInfinity;
      _isPlaying = false;
    }

    /// <summary>Notes that a message about <paramref name="serverTime"/> arrived at <paramref name="receivedAt"/>.</summary>
    public void Observe(double serverTime, double receivedAt)
    {
      var offset = receivedAt - serverTime;
      if (receivedAt - _windowStart > WindowLength)
      {
        _fastestBefore = _fastest;
        _latestBefore = double.IsPositiveInfinity(_fastest) ? offset : _latest;
        _windowStart = receivedAt;
        _fastest = _latest = offset;
        return;
      }

      _fastest = Math.Min(_fastest, offset);
      _latest = Math.Max(_latest, offset);
    }

    /// <summary>The server time to draw at <paramref name="now"/>. Never runs backwards but for a jump.</summary>
    public double PlaybackTime(double now)
    {
      var target = now - Fastest - Delay;
      if (!_isPlaying || Math.Abs(target - _playback) > JumpAt)
      {
        _isPlaying = true;
        _playback = target;
      }
      else
      {
        var elapsed = now - _playbackAt;
        var behind = target - (_playback + elapsed);
        _playback += elapsed + Math.Clamp(behind, -MaxSlew * elapsed, MaxSlew * elapsed);
      }

      _playbackAt = now;
      return _playback;
    }
  }
}
