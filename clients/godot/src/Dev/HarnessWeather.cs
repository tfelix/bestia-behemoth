using System.Collections.Generic;
using System.Globalization;
using BestiaBehemothClient.Game.World;
using Godot;

namespace BestiaBehemothClient.Dev
{
  /// <summary>Still, clear weather for a harness, with <c>--wet=0..1</c> on the ground or <c>--snow</c> lying on everything.</summary>
  public static class HarnessWeather
  {
    private const float DeepSnowLine = -500f;
    private const float NoSnowLine = 6000f;

    public static void Apply(Node harness, IReadOnlyDictionary<string, string> args)
    {
      var weather = harness.GetNode("/root/ConnectionManager").Get("weather").As<WeatherState>();
      if (weather == null)
      {
        return;
      }

      var snowLine = args.ContainsKey("snow") ? DeepSnowLine : NoSnowLine;
      weather.DebugKind = 0;
      weather.DebugCloudCover = 0f;
      weather.DebugWindSpeed = 0f;
      weather.DebugGroundWetness = args.TryGetValue("wet", out var wet) ? float.Parse(wet, CultureInfo.InvariantCulture) : 0f;
      weather.DebugSnowLine = snowLine;
      weather.DebugSnowFull = snowLine;
      weather.SkySeconds = 0.2f;
      weather.WettingSeconds = 0.2f;
      weather.DebugOverrideEnabled = true;
    }
  }
}
