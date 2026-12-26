using System.Collections.Generic;
using System.Globalization;
using BestiaBehemothClient.Bnet.Message;
using BestiaBehemothClient.Bnet.Message.Map;
using BestiaBehemothClient.Game.World;
using Godot;

namespace BestiaBehemothClient.Dev
{
  /// <summary>
  /// One kind of prop under the game's light, turned a quarter each, beside a post as tall as a master.
  /// </summary>
  /// <remarks>
  /// <c>DISPLAY=:0 godot --path clients/godot/src --resolution 1600x900 res://Dev/PropHarness/PropHarness.tscn
  /// -- --kind=128 [--height=2.2] [--variant=0] [--hour=13] [--distance=9] [--frames=200] [--out=/tmp/prop.png]</c>.
  /// <c>--kind</c> is the row in <see cref="PropAppearance"/>, the <c>StaticEntityKind</c> ordinal.
  /// </remarks>
  public partial class PropHarness : Node3D
  {
    private const float MasterHeight = 1.8f;
    private const int Turns = 4;
    private const int FirstCell = 10;
    private const int CellsApart = 3;

    private readonly Dictionary<string, string> _args = new();

    public override async void _Ready()
    {
      foreach (var arg in OS.GetCmdlineUserArgs())
      {
        var parts = arg.TrimStart('-').Split('=', 2);
        _args[parts[0]] = parts.Length > 1 ? parts[1] : "true";
      }

      AnchorClockAndWeather();
      BuildStage();

      var renderer = new StaticEntityRenderer();
      AddChild(renderer);
      renderer.Apply(ChunkStaticEntitiesSMSG.FromProto(PropInEveryTurn()));

      var frames = (int)Number("frames", 200);
      for (var i = 0; i < frames; i++)
      {
        await ToSignal(GetTree(), SceneTree.SignalName.ProcessFrame);
      }

      if (_args.TryGetValue("out", out var outPath))
      {
        await ToSignal(RenderingServer.Singleton, RenderingServer.SignalName.FramePostDraw);
        GetViewport().GetTexture().GetImage().SavePng(outPath);
        GD.Print($"[prop-harness] wrote {outPath}");
        GetTree().Quit();
      }
    }

    private double Number(string key, double fallback)
    {
      return _args.TryGetValue(key, out var text) ? double.Parse(text, CultureInfo.InvariantCulture) : fallback;
    }

    private global::Protocol.ChunkStaticEntitiesSMSG PropInEveryTurn()
    {
      var batch = new global::Protocol.ChunkStaticEntitiesSMSG { Pos = new global::Protocol.ChunkPos() };
      for (var turn = 0; turn < Turns; turn++)
      {
        batch.Entries.Add(new global::Protocol.ChunkStaticEntitiesSMSG.Types.Entry
        {
          EntityId = (ulong)(turn + 1),
          Kind = (uint)Number("kind", 0),
          Variant = (uint)Number("variant", 0),
          LocalX = (uint)(FirstCell + CellsApart * turn),
          LocalY = FirstCell,
          HeightDm = (uint)Mathf.RoundToInt(Number("height", 2.2) * 10),
          YawCentiradians = (uint)Mathf.RoundToInt(Mathf.Pi / 2 * turn * 100)
        });
      }

      return batch;
    }

    private void AnchorClockAndWeather()
    {
      var connection = GetNode("/root/ConnectionManager");
      connection.Get("world_clock").As<WorldClock>()?.Anchor(new WorldInfoSMSG
      {
        WorldAgeBestiaSeconds = 14 * 24 * 3600.0 + Number("hour", 13) * 3600.0,
        TimeSpeedFactor = 0.0001,
        HoursPerDay = 24,
        DaysPerMonth = 30,
        MonthsPerYear = 4,
        NightEndHour = 4,
        DawnEndHour = 6,
        DuskStartHour = 20,
        NightStartHour = 22
      });

      var weather = connection.Get("weather").As<WeatherState>();
      if (weather != null)
      {
        weather.DebugOverrideEnabled = true;
        weather.DebugKind = 0;
        weather.DebugCloudCover = 0.0f;
        weather.DebugWindSpeed = 0.0f;
        weather.SkySeconds = 0.2f;
      }
    }

    private void BuildStage()
    {
      AddChild(new MeshInstance3D
      {
        Mesh = new PlaneMesh { Size = new Vector2(80, 80) },
        MaterialOverride = new StandardMaterial3D { AlbedoColor = new Color(0.42f, 0.4f, 0.36f) },
        Position = new Vector3(16, 0, FirstCell)
      });

      AddChild(new MeshInstance3D
      {
        Mesh = new CapsuleMesh { Height = MasterHeight, Radius = 0.25f },
        Position = new Vector3(FirstCell - 1.5f, MasterHeight / 2, FirstCell)
      });

      var middle = FirstCell + CellsApart * (Turns - 1) / 2f - 0.5f;
      var camera = new Camera3D { Current = true, Fov = 50 };
      AddChild(camera);
      camera.Position = new Vector3(middle, 3.2f, FirstCell + (float)Number("distance", 9));
      camera.LookAt(new Vector3(middle, 1.1f, FirstCell));
    }
  }
}
